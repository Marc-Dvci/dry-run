package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.abs

/**
 * The bed that often comes home with the chair. It has the size of a full electric home care bed, 36 inches wide and
 * 88 inches long. Once in the room it is a piece of furniture like the others: it can be slid, and it stops a chair.
 */
object CareBed {
    const val ID = "care-bed"
    const val NAME = "hospital bed"
    const val WIDTH = 0.91
    const val LENGTH = 2.24

    /** Top of the board at the head. Mattress and side rails stay under the height of the armrests. */
    const val BOARD = 0.95
    private const val BOARD_DEPTH = 0.06

    /** The bed with its middle at [pose]. Whoever lies in it looks the way the pose faces. */
    fun at(pose: Pose): Obstacle {
        val w = WIDTH / 2
        val l = LENGTH / 2
        fun outline(front: Double, back: Double) = listOf(Vec2(-w, front), Vec2(w, front), Vec2(w, back), Vec2(-w, back)).map(pose::toWorld)
        return Obstacle(
            ID,
            Kind.BED,
            listOf(Slab(outline(-l, l), 0.0, Chair.KNEE_HEIGHT), Slab(outline(l - BOARD_DEPTH, l), Chair.KNEE_HEIGHT, BOARD)),
            name = NAME,
        )
    }

    /** How a bed made by [at] stands now, wherever it has been slid since. */
    fun poseOf(bed: Obstacle): Pose {
        val board = ConvexPolygon.of(bed.slabs.last().outline).centre
        val c = bed.centre
        return Pose(c.x, c.z, yawToward(board, c))
    }

    /** The bed turned a quarter, shifted as little as it takes to stand clear of everything. Null when there is no room. */
    fun turned(bed: Obstacle, room: Room): Obstacle? {
        val p = poseOf(bed)
        val shifts = (0..SHIFTS).flatMap { i -> (-i..i).flatMap { j -> listOf(Vec2(i * SHIFT, j * SHIFT), Vec2(-i * SHIFT, j * SHIFT), Vec2(j * SHIFT, i * SHIFT), Vec2(j * SHIFT, -i * SHIFT)) } }
        return shifts
            .distinct()
            .sortedBy { it.length() }
            .firstNotNullOfOrNull { by -> at(Pose(p.x + by.x, p.z + by.z, wrapAngle(p.yaw - PI / 2))).takeIf { room.accepts(it) } }
    }

    private const val SHIFT = 0.1
    private const val SHIFTS = 14
}

/**
 * Where a bed can stand in a room: its head against a wall, clear of the doors, with room for [chair]
 * along one of its sides. The spots are in order, the one easiest to see from [eye] first.
 */
class BedSpots(private val room: Room, private val chair: Chair, private val eye: Vec2 = Vec2.ZERO, private val looking: Vec2 = Vec2(0.0, -1.0)) {
    private val doors = room.obstacles.filter { it.kind == Kind.DOOR }

    fun find(most: Int = 6): List<Pose> {
        val spots =
            walls().flatMap { (a, b, inward) ->
                val length = a.distanceTo(b)
                if (length < CareBed.WIDTH) return@flatMap emptyList()
                val along = (b - a).normalized()
                val spare = length - CareBed.WIDTH
                val steps = (spare / APART).toInt()
                (0..steps).map { k ->
                    val at = a + along * (CareBed.WIDTH / 2 + (if (steps == 0) spare / 2 else spare * k / steps)) + inward * (CareBed.LENGTH / 2 + OFF_THE_WALL)
                    Pose(at.x, at.z, yawToward(Vec2.ZERO, inward))
                }
            }
        val ranked = spots.filter(::stands).sortedBy(::cost)
        val kept = ArrayList<Pose>()
        for (s in ranked) {
            if (kept.size == most) break
            if (kept.none { it.position.distanceTo(s.position) < DIFFERENT } && reachable(s)) kept.add(s)
        }
        return kept
    }

    /** Everything a bed can have its head against, with the way that leads into the room: the edge of the floor, then both faces of each wall. */
    private fun walls(): List<Triple<Vec2, Vec2, Vec2>> {
        val edge = room.floor
        val edges =
            edge.indices.map { i ->
                val a = edge[i]
                val b = edge[(i + 1) % edge.size]
                val n = (b - a).normalized().let { Vec2(-it.z, it.x) }
                Triple(a, b, if (pointInOutline((a + b) * 0.5 + n * 0.05, edge)) n else -n)
            }
        val faces =
            room.obstacles.filter { it.kind == Kind.WALL }.flatMap { it.slabs }.flatMap { it.parts }.flatMap { wall ->
                val pts = wall.points
                pts.indices.map { i ->
                    val a = pts[i]
                    val b = pts[(i + 1) % pts.size]
                    Triple(a, b, (b - a).normalized().let { Vec2(it.z, -it.x) })
                }
            }
        return edges + faces
    }

    private fun stands(p: Pose): Boolean {
        val bed = CareBed.at(p)
        return room.accepts(bed, tolerance = 0.0) && bed.hull.signedDistance(eye) > AROUND_THE_PERSON && doors.none { bed.gapTo(it) < BEFORE_A_DOOR }
    }

    /** A bed nobody can sit down beside is of no use: the chair must fit along one of the long sides. */
    private fun reachable(p: Pose): Boolean {
        val with = room.plus(CareBed.at(p))
        return listOf(1.0, -1.0).any { side ->
            val beside = p.toWorld(Vec2(side * (CareBed.WIDTH / 2 + chair.width / 2 + Places.BESIDE), 0.0))
            pointInOutline(beside, room.floor) && listOf(p.yaw, wrapAngle(p.yaw + PI)).any { clearance(chair, Pose(beside.x, beside.z, it), with) > 0.02 }
        }
    }

    private fun cost(p: Pose): Double {
        val to = p.position - eye
        val aside = if (to.length() < 0.01) PI else kotlin.math.acos(to.normalized().dot(looking).coerceIn(-1.0, 1.0))
        return abs(to.length() - EASY_TO_SEE) + aside * 1.5
    }

    private companion object {
        const val APART = 0.25
        const val OFF_THE_WALL = 0.02
        const val DIFFERENT = 0.8
        const val AROUND_THE_PERSON = 0.9
        const val BEFORE_A_DOOR = 1.1
        const val EASY_TO_SEE = 2.8
    }
}
