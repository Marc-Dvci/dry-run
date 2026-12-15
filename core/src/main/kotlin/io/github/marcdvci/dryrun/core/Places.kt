package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.abs

/**
 * Finds where a person in a chair would stop: alongside the bed, knees under the table, in front of the
 * door. Each place keeps several poses, so a route may end at whichever side can be reached.
 */
class Places(private val room: Room, private val chair: Chair, private val map: ClearanceMap) {

    fun find(): List<Place> {
        val found =
            room.obstacles.mapNotNull { o ->
                val poses = usable(posesAt(o)).ifEmpty { return@mapNotNull null }
                val starts = if (o.kind == Kind.DOOR) usable(entering(o.hull)).ifEmpty { poses } else poses
                Place(o.id, title(o), poses, o.id, starts)
            } +
                room.surfaces.mapNotNull { s ->
                    val poses = usable(facing(s.outline, UNDER_A_TABLE)).ifEmpty { return@mapNotNull null }
                    Place(s.id, s.name.replaceFirstChar(Char::uppercase), poses)
                }
        // Two doors need two names.
        val counts = found.groupingBy { it.name }.eachCount()
        val seen = HashMap<String, Int>()
        return found.map { p ->
            if (counts.getValue(p.name) == 1) p else p.copy(name = "${p.name} ${seen.merge(p.name, 1, Int::plus)}")
        }
    }

    private fun title(o: Obstacle) =
        when (o.kind) {
            Kind.SCREEN -> "TV"
            Kind.OTHER -> o.name
            else -> o.name
        }.replaceFirstChar(Char::uppercase)

    private fun posesAt(o: Obstacle): List<Pose> =
        when (o.kind) {
            Kind.SOFA, Kind.BED -> alongside(o)
            Kind.CHAIR -> if (o.name == "armchair") alongside(o) else emptyList()
            Kind.TABLE -> if (o.name in SIT_AT) facing(o.hull, UNDER_A_TABLE) else emptyList()
            Kind.DOOR -> facing(o.hull, listOf(0.10, 0.20, 0.35), centred = true)
            Kind.WINDOW -> if (o.slabs.any { it.bottom < 0.5 }) facing(o.hull, listOf(0.20, 0.35, 0.55, 0.80), centred = true) else emptyList()
            Kind.BASIN, Kind.FRIDGE, Kind.WASHER -> facing(o.hull, listOf(0.05, 0.15, 0.30), centred = true)
            Kind.TOILET, Kind.BATH -> alongside(o)
            else -> emptyList()
        }

    /** The poses that fit; when none does, the ones that nearly fit, so the trip can say what is missing. */
    private fun usable(candidates: List<Pose>): List<Pose> {
        val onFloor = candidates.filter { pointInOutline(it.position, room.floor) }
        val free = onFloor.filter { map.sample(it) >= 0.005 }
        val pool = free.ifEmpty { onFloor.filter { map.sample(it) > -0.28 } }
        return spread(pool.sortedByDescending { map.sample(it) })
    }

    /** Parallel to a side and a hand's width from it, as for sliding across. A seat is entered from its front. */
    private fun alongside(o: Obstacle): List<Pose> {
        val front = o.front.takeIf { o.kind == Kind.SOFA || o.kind == Kind.CHAIR }
        return (if (o.kind == Kind.BED) longSides(o.hull) else sides(o.hull))
            .filter { (_, n) -> front == null || n.dot(front) > 0.8 }
            .flatMap { (p, n) ->
                val at = p + n * (chair.width / 2 + BESIDE)
                val along = yawToward(Vec2.ZERO, Vec2(-n.z, n.x))
                listOf(Pose(at.x, at.z, along), Pose(at.x, at.z, wrapAngle(along + PI)))
            }
    }

    /** Looking straight at a side, with the footrests [gaps] away from it (negative: under it). */
    private fun facing(hull: ConvexPolygon, gaps: List<Double>, centred: Boolean = false): List<Pose> =
        sides(hull, centred).flatMap { (p, n) ->
            gaps.map { g ->
                val at = p + n * (chair.frontOverhang + g)
                Pose(at.x, at.z, yawToward(at, p))
            }
        }

    /** Just inside a door, with one's back to it. */
    private fun entering(door: ConvexPolygon): List<Pose> =
        sides(door, centred = true).flatMap { (p, n) ->
            listOf(0.05, 0.15, 0.30).map { g ->
                val at = p + n * (chair.rearOverhang + g)
                Pose(at.x, at.z, yawToward(p, at))
            }
        }

    /** One sits down on the side of a bed, not on its foot: the sides that are clearly the shorter ones are left out. */
    private fun longSides(hull: ConvexPolygon): List<Pair<Vec2, Vec2>> {
        val pts = hull.points
        val lengths = pts.indices.associate { i -> i to pts[i].distanceTo(pts[(i + 1) % pts.size]) }
        val ways = lengths.filter { it.value > lengths.values.max() * 0.8 }.keys.map { i -> (pts[(i + 1) % pts.size] - pts[i]).normalized().let { e -> Vec2(e.z, -e.x) } }
        return sides(hull).filter { (_, n) -> ways.any { it.dot(n) > 0.95 } }
    }

    /** Points along the hull with the direction that leads away from it. */
    private fun sides(hull: ConvexPolygon, centred: Boolean = false): List<Pair<Vec2, Vec2>> {
        val pts = hull.points
        if (pts.size < 2) return emptyList()
        val longest = pts.indices.maxOf { pts[it].distanceTo(pts[(it + 1) % pts.size]) }
        return pts.indices.flatMap { i ->
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val length = a.distanceTo(b)
            if (length < 0.02 || centred && length < longest * 0.6) return@flatMap emptyList()
            val e = (b - a).normalized()
            val out = Vec2(e.z, -e.x)
            val n = if (centred) 1 else (length / 0.2).toInt().coerceAtLeast(1)
            (0 until n).map { k -> a + (b - a) * ((k + 0.5) / n) to out }
        }
    }

    private fun spread(sorted: List<Pose>): List<Pose> {
        val kept = ArrayList<Pose>()
        for (p in sorted) {
            if (kept.size == MOST_POSES) break
            if (kept.none { it.position.distanceTo(p.position) < 0.25 && abs(wrapAngle(it.yaw - p.yaw)) < 0.5 }) kept.add(p)
        }
        return kept
    }

    companion object {
        const val BESIDE = 0.06

        private val SIT_AT = setOf("dining table", "desk")

        /** How far the footrests go under a table, from a comfortable reach down to just short of it. */
        private val UNDER_A_TABLE = listOf(-0.38, -0.25, -0.10, 0.05)
        const val MOST_POSES = 10

        /** The journeys of an ordinary day through the places a room has. */
        fun day(places: List<Place>, room: Room): List<Trip> {
            fun of(vararg kinds: Kind) =
                kinds.flatMap { k -> places.filter { p -> p.obstacleId?.let { room[it]?.kind } == k } }
            val bed = of(Kind.BED).firstOrNull()
            val seat = of(Kind.SOFA).firstOrNull()
            val rest = bed ?: seat
            val bathroom = of(Kind.TOILET, Kind.BASIN, Kind.BATH).firstOrNull()
            val table = (of(Kind.TABLE) + places.filter { it.obstacleId == null }).firstOrNull()
            val doors = of(Kind.DOOR)
            val view = of(Kind.WINDOW).firstOrNull()
            return buildList {
                for (d in doors) if (rest != null) add(Trip(d, rest))
                if (rest != null && bathroom != null) add(Trip(rest, bathroom))
                if (bed != null && seat != null) add(Trip(bed, seat))
                if (table != null) (seat ?: rest)?.let { add(Trip(it, table)) }
                if (view != null && bed == null) (table ?: rest)?.let { add(Trip(it, view)) }
                if (doors.size > 1) add(Trip(doors[0], doors[1]))
                if (doors.size == 1 && table != null && bed != null) add(Trip(table, doors[0]))
                if (isEmpty() && places.size > 1) add(Trip(places[0], places[1]))
            }.take(MOST_TRIPS)
        }

        /** The day is kept to five trips, most important first: a card shows five, and a sixth tile to describe a day. */
        const val MOST_TRIPS = 5
    }
}
