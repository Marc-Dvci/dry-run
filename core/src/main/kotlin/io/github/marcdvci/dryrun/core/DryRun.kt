package io.github.marcdvci.dryrun.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** One journey of the day: from one place to another. [note] says when, in the person's own words. */
data class Trip(val from: Place, val to: Place, val note: String? = null) {
    val name
        get() = "${from.name} to ${to.name}"
}

enum class Verdict {
    /** The chair passes with room for hands. */
    CLEAR,
    /** The chair passes, but knuckles or footrests are close to touching. */
    TIGHT,
    /** The chair does not pass. */
    STUCK,
}

/** A spot where the chair touches, or nearly does. */
data class Squeeze(
    val pose: Pose,
    val verdict: Verdict,
    /** Gap left around the chair here; negative when it would overlap something. */
    val clearance: Double,
    val between: List<Obstacle>,
    /** Free width between the two things, when the chair passes straight between them. */
    val opening: Double?,
    /** Width the chair needs to pass here with room for hands. */
    val needed: Double,
) {
    /** How much wider the spot must become for a comfortable pass. */
    val missing: Double
        get() = if (opening != null) max(0.0, needed - opening) else max(0.0, 2 * (needed - clearance))
}

data class TripResult(
    val trip: Trip,
    val verdict: Verdict,
    /** Narrowest gap of the widest route there is. */
    val gap: Double,
    val drive: Drive?,
    val squeezes: List<Squeeze>,
    /** Where a chair that does not pass comes to a halt, as a position in [Drive.poses]. */
    val stopsAt: Int? = null,
)

/** Where the chair can go at all, as a share of the floor and cell by cell. */
data class Reach(val map: ClearanceMap, val cells: ByteArray, val share: Double, val turningSpots: Int) {
    companion object {
        const val NEVER: Byte = 0
        const val TIGHT: Byte = 1
        const val CLEAR: Byte = 2
    }
}

/** Sends a chair through a room, trip by trip. Several trips may be driven at the same time. */
class DryRun(val room: Room, val chair: Chair, val map: ClearanceMap = ClearanceMap.build(room, chair)) {
    private val widest by lazy { WidestRoute(map) }

    fun run(trips: List<Trip>): List<TripResult> = trips.map(::run)

    fun run(trip: Trip): TripResult {
        val start = trip.from.starts.filter { map.nearest(it) >= 0 }.maxByOrNull { map.sample(it) }
        val goals = trip.to.poses.map(map::nearest).filter { it >= 0 }
        if (start == null || goals.isEmpty()) return TripResult(trip, Verdict.STUCK, -1.0, null, emptyList())
        val found =
            widest.between(map.nearest(start), goals)
                ?: return TripResult(trip, Verdict.STUCK, -1.0, null, emptyList())
        val comfort = chair.sideMargin
        val allowed = minOf(found.gap - GRID_SLACK, comfort)
        // Any stopping place that can be reached as comfortably will do, not only the very widest one.
        val open = widest.reachable(map.nearest(start), allowed)
        val targets = trip.to.poses.filter { p -> map.nearest(p).let { it >= 0 && (open[it] || it in found.goals) } }
        val drive =
            DrivePlanner(map, allowed, comfort + 0.05).drive(start, targets)
                // A tangled room: settle for a route that is less elegant and a little closer to things.
                ?: DrivePlanner(map, allowed - 0.02, comfort, greed = 3.0).drive(start, targets, limit = 600_000)
        val line = drive?.poses ?: widest.trace(map.nearest(start), found.goals, found.gap - 1e-6)
        val squeezes = squeezesAlong(line).let { it + hiddenTurn(line, found.gap, it) }
        val verdict =
            squeezes.maxOfOrNull { it.verdict }
                ?: when {
                    found.gap < -GRID_SLACK -> Verdict.STUCK
                    drive == null || drive.changesOfDirection > MANY_SHUFFLES -> Verdict.TIGHT
                    else -> Verdict.CLEAR
                }
        return TripResult(trip, verdict, found.gap, drive, squeezes, if (verdict == Verdict.STUCK) drive?.let { halt(it.poses) } else null)
    }

    /**
     * The planned route of a trip that does not pass runs on through whatever is in the way. The chair gets as far
     * as the last pose before it would touch. A start that is itself too tight does not count: one begins there.
     */
    private fun halt(poses: List<Pose>): Int? {
        val touches = { p: Pose -> map.sample(p) < NEAR_TOUCH && clearance(chair, p, room) < -OVERLAP }
        val free = poses.indexOfFirst { !touches(it) }
        if (free < 0) return null
        return (free until poses.size).firstOrNull { touches(poses[it]) }?.let { maxOf(it - 1, 0) }
    }

    /**
     * The spots of a drive where less than a hand's width is left. Each is measured again: a straight pass
     * from the two things beside the chair, a turn by searching the widest way through it on a fine grid.
     */
    fun squeezesAlong(poses: List<Pose>): List<Squeeze> {
        if (poses.isEmpty()) return emptyList()
        // The first and last poses sit right next to a bed or a table on purpose.
        val quiet = { p: Pose -> near(p, poses.first(), AT_A_PLACE) || near(p, poses.last(), AT_A_PLACE) }
        val candidates = poses.indices.filter { !quiet(poses[it]) && map.sample(poses[it]) < chair.sideMargin + GRID_SLACK }
        val spots = ArrayList<MutableList<Int>>()
        for (i in candidates) {
            val last = spots.lastOrNull()
            if (last != null && poses[i].position.distanceTo(poses[last.last()].position) < SAME_SPOT / 2) last.add(i)
            else spots.add(mutableListOf(i))
        }
        val found = spots.mapNotNull { spot -> measure(poses, spot) }.filter { it.verdict != Verdict.CLEAR }
        return found.fold(ArrayList()) { kept, s ->
            val twin = kept.indexOfFirst { it.pose.position.distanceTo(s.pose.position) < SAME_SPOT }
            if (twin < 0) kept.add(s) else if (s.clearance < kept[twin].clearance) kept[twin] = s
            kept
        }
    }

    /**
     * A corner can be impossible although both ways into it are wide enough. When the map says the route is
     * blocked and no opening explains it, the tightest moment is searched again on the fine grid.
     */
    private fun hiddenTurn(line: List<Pose>, gap: Double, known: List<Squeeze>): List<Squeeze> {
        if (gap >= 0 || line.size < 3 || known.any { it.verdict == Verdict.STUCK }) return emptyList()
        val inner = line.indices.filter { !near(line[it], line.first(), AT_A_PLACE) && !near(line[it], line.last(), AT_A_PLACE) }
        val at = inner.minByOrNull { map.sample(line[it]) } ?: return emptyList()
        val refined = widestNear(line, at) + FINE_SLACK
        if (refined > -CERTAIN) return emptyList()
        return listOf(describe(line[at]).copy(verdict = Verdict.STUCK, clearance = refined, opening = null, needed = chair.sideMargin))
    }

    private fun measure(poses: List<Pose>, spot: List<Int>): Squeeze? {
        val tightest = spot.minBy { map.sample(poses[it]) }
        val lowest = map.sample(poses[tightest])
        val straight =
            spot
                .filter { map.sample(poses[it]) < lowest + GRID_SLACK }
                .map { describe(poses[it]) }
                .filter { it.opening != null }
                .minByOrNull { it.opening!! }
        if (straight != null) return straight
        val here = describe(poses[tightest])
        val gap = widestNear(poses, tightest)
        return here.copy(clearance = gap, verdict = verdictFor(gap + FINE_SLACK))
    }

    /** The gap of the widest way through the surroundings of one pose, on a grid of two centimetres. */
    private fun widestNear(poses: List<Pose>, at: Int): Double {
        val c = poses[at].position
        val inside = { p: Pose -> abs(p.x - c.x) < WINDOW && abs(p.z - c.z) < WINDOW }
        var first = at
        while (first > 0 && inside(poses[first - 1])) first--
        var last = at
        while (last < poses.size - 1 && inside(poses[last + 1])) last++
        val fine =
            ClearanceMap.build(
                room, chair, c.x - WINDOW, c.x + WINDOW, c.z - WINDOW, c.z + WINDOW, FINE_CELL, FINE_HEADINGS)
        return WidestRoute(fine).between(fine.nearest(poses[first]), listOf(fine.nearest(poses[last])))?.gap
            ?: map.sample(poses[at])
    }

    /** Names what is in the way at [pose] and measures the opening, exactly. */
    fun describe(pose: Pose): Squeeze {
        val near = contacts(chair, pose, room, within = 0.45)
        val first = near.firstOrNull()
        val outline = chair.outline.at(pose)
        val margin = chair.sideMargin
        if (first == null) {
            return Squeeze(pose, Verdict.CLEAR, ClearanceMap.CAP, emptyList(), null, margin)
        }
        val opposite = near.drop(1).firstOrNull { it.direction.dot(first.direction) < -OPPOSITE }
        val axis = first.direction
        // Straight passes only: the obstacle is to the side of the chair, not ahead of it.
        val sideways = abs(axis.dot(pose.right)) > OPPOSITE
        if (opposite != null && sideways) {
            val opening = openingBetween(first, opposite, pose) ?: (extent(outline, axis) + first.clearance + opposite.clearance)
            val spare = (opening - chair.width) / 2
            return Squeeze(
                pose,
                verdictFor(spare),
                spare,
                listOf(first.obstacle, opposite.obstacle),
                opening,
                chair.width + 2 * margin,
            )
        }
        val reach = if (first.clearance < 0) margin + 0.15 else margin + 0.03
        val others = near.filter { it.clearance < reach }.map { it.obstacle }.ifEmpty { listOf(first.obstacle) }.distinctBy { it.id }
        return Squeeze(pose, verdictFor(first.clearance), first.clearance, others.take(2), null, margin)
    }

    /** What a tape measure between the two things would say, if it is here that they come closest. */
    private fun openingBetween(a: Contact, b: Contact, pose: Pose): Double? {
        val (p, q) = closestPoints(a.part, b.part)
        val middle = (p + q) * 0.5
        val here = chair.outline.at(pose).signedDistance(middle) < NEARBY
        return if (here && gap(a.part, b.part) > 0) p.distanceTo(q) else null
    }

    private fun verdictFor(gap: Double) =
        when {
            gap < -TOUCH -> Verdict.STUCK
            gap < chair.sideMargin - TOUCH -> Verdict.TIGHT
            else -> Verdict.CLEAR
        }

    /** Every part of the floor the chair can get to from [start]. */
    fun reach(start: Pose): Reach {
        val from = map.nearest(start)
        val tight = widest.reachable(from, 0.0)
        val clear = widest.reachable(from, chair.sideMargin)
        val cells = ByteArray(map.nx * map.nz)
        var covered = 0
        var floor = 0
        var spots = 0
        for (iz in 0 until map.nz) for (ix in 0 until map.nx) {
            var state = Reach.NEVER
            var all = true
            for (h in 0 until map.headings) {
                val i = map.index(h, ix, iz)
                if (clear[i]) state = Reach.CLEAR else if (tight[i] && state == Reach.NEVER) state = Reach.TIGHT
                if (!clear[i]) all = false
            }
            cells[iz * map.nx + ix] = state
            if (all) spots++
            if (pointInOutline(Vec2(map.originX + ix * map.cell, map.originZ + iz * map.cell), room.floor)) {
                floor++
                if (state != Reach.NEVER) covered++
            }
        }
        return Reach(map, cells, if (floor == 0) 0.0 else covered.toDouble() / floor, spots)
    }

    private fun near(a: Pose, b: Pose, d: Double) = a.position.distanceTo(b.position) < d

    companion object {
        const val GRID_SLACK = 0.02
        const val SAME_SPOT = 0.55
        const val AT_A_PLACE = 0.25
        const val TOUCH = 0.004
        const val OPPOSITE = 0.90
        const val NEARBY = 0.15

        /** A turn is called impossible only when it fails by more than the fine grid can be wrong. */
        const val CERTAIN = 0.02
        const val WINDOW = 0.8
        const val FINE_CELL = 0.02
        const val FINE_HEADINGS = 120

        /** What a fine grid can miss: half a cell each way, and half a step of heading. */
        const val FINE_SLACK = 0.012
        const val MANY_SHUFFLES = 4

        /** A drive may graze things by this much: it is how far the grid can be wrong. */
        const val OVERLAP = 0.015
        const val NEAR_TOUCH = 0.06
    }
}

/** Centimetres, rounded up when a gap is needed and down when a gap is offered, so advice never flatters. */
fun cm(metres: Double): Int = (metres * 100).roundToInt()

fun cmUp(metres: Double): Int = ceil(metres * 100 - 1e-6).toInt()
