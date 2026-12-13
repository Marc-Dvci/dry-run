package io.github.marcdvci.dryrun.core

import kotlin.math.max
import kotlin.math.min

/** What a piece of the room is. The names match the labels PICO scene understanding gives to planes. */
enum class Kind(val label: String, val movable: Boolean) {
    WALL("wall", false),
    FLOOR_EDGE("edge of the floor", false),
    STEP("step", false),
    DOOR_FRAME("door frame", false),
    COLUMN("column", false),
    STAIRS("stairs", false),
    BED("bed", true),
    SOFA("sofa", true),
    CHAIR("chair", true),
    TABLE("table", true),
    CABINET("cabinet", true),
    LAMP("lamp", true),
    PLANT("plant", true),
    SCREEN("screen", true),
    FRIDGE("fridge", false),
    WASHER("washing machine", false),
    CURTAIN("curtain", false),
    RUG("rug", true),
    BATH("bath", false),
    TOILET("toilet", false),
    BASIN("basin", false),
    OTHER("object", true),
}

/**
 * Something that stands on the floor, seen from above. [bottom] and [top] are heights over the floor; a
 * table top has a [bottom] above the knees, so the front of a chair can slide under it.
 */
data class Obstacle(
    val id: String,
    val kind: Kind,
    val outline: List<Vec2>,
    val bottom: Double,
    val top: Double,
    val name: String = kind.label,
    val movable: Boolean = kind.movable,
) {
    init {
        require(outline.isNotEmpty()) { "Obstacle $id has no outline" }
        require(top > bottom) { "Obstacle $id has no height" }
    }

    val parts: List<ConvexPolygon> by lazy { convexParts(outline) }

    val centre: Vec2 by lazy { outline.reduce { a, b -> a + b } * (1.0 / outline.size) }

    fun moved(by: Vec2) = copy(outline = outline.map { it + by })

    fun turned(yaw: Double) = centre.let { c -> copy(outline = outline.map { (it - c).rotated(yaw) + c }) }

    /** Gap to another obstacle, ignoring pairs that never share a height. */
    fun gapTo(other: Obstacle): Double {
        if (bottom >= other.top || other.bottom >= top) return Double.MAX_VALUE
        return parts.minOf { a -> other.parts.minOf { b -> gap(a, b) } }
    }
}

/** A named place a person goes to: beside the bed, at the table, through the door. */
data class Place(val id: String, val name: String, val poses: List<Pose>, val obstacleId: String? = null)

/** One level of floor and everything that stands on it. */
data class Room(
    val name: String,
    val floor: List<Vec2>,
    val obstacles: List<Obstacle>,
    val places: List<Place> = emptyList(),
) {
    init {
        require(floor.size >= 3) { "The floor needs at least three corners" }
    }

    val minX = floor.minOf { it.x }
    val maxX = floor.maxOf { it.x }
    val minZ = floor.minOf { it.z }
    val maxZ = floor.maxOf { it.z }

    val floorArea: Double by lazy { kotlin.math.abs(signedArea(floor)) }

    operator fun get(id: String): Obstacle? = obstacles.firstOrNull { it.id == id }

    fun with(obstacle: Obstacle) = copy(obstacles = obstacles.map { if (it.id == obstacle.id) obstacle else it })

    fun without(id: String) = copy(obstacles = obstacles.filterNot { it.id == id })

    /** The edge of the floor, as barriers a chair may not cross. */
    val edges: List<Obstacle> by lazy {
        floor.indices.map { i ->
            Obstacle(
                "edge-$i",
                Kind.FLOOR_EDGE,
                listOf(floor[i], floor[(i + 1) % floor.size]),
                0.0,
                WALL_HEIGHT,
            )
        }
    }

    /** Whether [obstacle] could stand here: on the floor and not inside another thing. */
    fun accepts(obstacle: Obstacle, tolerance: Double = 0.01): Boolean {
        if (obstacle.outline.any { !pointInOutline(it, floor) && distanceToOutline(it, floor) > tolerance }) return false
        return obstacles.none { other ->
            other.id != obstacle.id && other.kind != Kind.RUG && obstacle.gapTo(other) < -tolerance
        }
    }

    companion object {
        const val WALL_HEIGHT = 2.4
    }
}

fun distanceToOutline(p: Vec2, outline: List<Vec2>): Double =
    outline.indices.minOf { distanceToSegment(p, outline[it], outline[(it + 1) % outline.size]) }

/** The gap between a chair at [pose] and one obstacle, over the heights they share. */
fun clearance(chair: Chair, pose: Pose, obstacle: Obstacle): Double {
    var best = Double.MAX_VALUE
    for (part in chair.parts) {
        if (part.bottom >= obstacle.top || obstacle.bottom >= part.top || obstacle.top <= chair.climb) continue
        val placed = part.outline.at(pose)
        for (o in obstacle.parts) best = min(best, gap(o, placed))
    }
    return best
}

/** The smallest gap between a chair at [pose] and anything in the room. Negative means it does not fit. */
fun clearance(chair: Chair, pose: Pose, room: Room): Double {
    var best = Double.MAX_VALUE
    for (o in room.obstacles) best = min(best, clearance(chair, pose, o))
    for (e in room.edges) best = min(best, clearance(chair, pose, e))
    if (!pointInOutline(pose.position, room.floor)) best = min(best, -distanceToOutline(pose.position, room.floor))
    return best
}

/** The obstacles a chair at [pose] is closest to, nearest first. */
fun contacts(chair: Chair, pose: Pose, room: Room, within: Double): List<Contact> =
    (room.obstacles + room.edges)
        .map { Contact(it, clearance(chair, pose, it), directionTo(chair, pose, it)) }
        .filter { it.clearance <= within }
        .sortedBy { it.clearance }

/** [direction] points from the chair to the obstacle. */
data class Contact(val obstacle: Obstacle, val clearance: Double, val direction: Vec2)

private fun directionTo(chair: Chair, pose: Pose, obstacle: Obstacle): Vec2 {
    val placed = chair.outline.at(pose)
    var best = Double.MAX_VALUE
    var direction = Vec2.ZERO
    for (part in obstacle.parts) {
        // The shortest way to separate (or join) two convex shapes runs from the origin to the
        // nearest edge of their configuration obstacle.
        val c = configurationObstacle(part, placed)
        val d = c.signedDistance(Vec2.ZERO)
        if (d >= best) continue
        best = d
        val side =
            c.points.indices.minBy {
                closestOnSegment(Vec2.ZERO, c.points[it], c.points[(it + 1) % c.points.size]).length()
            }
        val a = c.points[side]
        val b = c.points[(side + 1) % c.points.size]
        val nearest = closestOnSegment(Vec2.ZERO, a, b)
        direction =
            when {
                // Just touching: the closest point says nothing, the side that is touched does.
                nearest.length() < 1e-6 -> Vec2(a.z - b.z, b.x - a.x).normalized()
                d >= 0 -> nearest.normalized()
                else -> -nearest.normalized()
            }
    }
    return direction
}

/** Width of an outline measured along [axis]. */
fun extent(outline: ConvexPolygon, axis: Vec2): Double {
    var lo = Double.MAX_VALUE
    var hi = -Double.MAX_VALUE
    for (p in outline.points) {
        val d = p.dot(axis)
        lo = min(lo, d)
        hi = max(hi, d)
    }
    return hi - lo
}
