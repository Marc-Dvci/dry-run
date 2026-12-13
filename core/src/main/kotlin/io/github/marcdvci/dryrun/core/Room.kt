package io.github.marcdvci.dryrun.core

import kotlin.math.max
import kotlin.math.min

/** What a piece of the room is. The names match the labels PICO scene understanding gives to planes. */
enum class Kind(val label: String, val movable: Boolean) {
    WALL("wall", false),
    FLOOR_EDGE("edge of the floor", false),
    STEP("step", false),
    DOOR("door", false),
    WINDOW("window", false),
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

/** A layer of an obstacle: its outline seen from above between two heights over the floor. */
data class Slab(val outline: List<Vec2>, val bottom: Double, val top: Double) {
    init {
        require(outline.isNotEmpty()) { "A slab needs an outline" }
        require(top > bottom) { "A slab needs a height" }
    }

    val parts: List<ConvexPolygon> by lazy { convexParts(outline) }

    fun sharesHeightWith(bottom: Double, top: Double) = this.bottom < top && bottom < this.top

    inline fun map(move: (Vec2) -> Vec2) = copy(outline = outline.map(move))
}

/**
 * Something that stands on the floor. It is kept as layers, because what stops the wheels is not what stops
 * the armrests: a table may be a thin leg near the floor and a wide top above the knees.
 */
data class Obstacle(
    val id: String,
    val kind: Kind,
    val slabs: List<Slab>,
    val name: String = kind.label,
    val movable: Boolean = kind.movable,
) {
    constructor(
        id: String,
        kind: Kind,
        outline: List<Vec2>,
        bottom: Double,
        top: Double,
        name: String = kind.label,
        movable: Boolean = kind.movable,
    ) : this(id, kind, listOf(Slab(outline, bottom, top)), name, movable)

    init {
        require(slabs.isNotEmpty()) { "Obstacle $id has no shape" }
    }

    val top = slabs.maxOf { it.top }

    /**
     * The way a seat faces: from its backrest, the part above the knees, toward its seat. Null when
     * the shape does not tell.
     */
    val front: Vec2? by lazy {
        val high = slabs.filter { it.bottom >= Chair.KNEE_HEIGHT - 0.01 }.flatMap { it.outline }
        val low = slabs.filter { it.bottom < Chair.KNEE_HEIGHT - 0.01 }.flatMap { it.outline }
        if (high.isEmpty() || low.isEmpty()) return@lazy null
        fun middle(p: List<Vec2>) = ConvexPolygon.of(p).let { h -> h.points.reduce { a, b -> a + b } * (1.0 / h.points.size) }
        val d = weighted(slabs.filter { it.bottom >= Chair.KNEE_HEIGHT - 0.01 })?.let { middle(low) - it } ?: return@lazy null
        if (d.length() < 0.04) null else d.normalized()
    }

    private fun weighted(layers: List<Slab>): Vec2? {
        var sum = Vec2.ZERO
        var area = 0.0
        for (p in layers.flatMap { it.parts }) {
            sum += p.centre * p.area()
            area += p.area()
        }
        return if (area < 1e-6) null else sum * (1 / area)
    }

    /** The hull of everything, for drawing and for choosing places around it. */
    val hull: ConvexPolygon by lazy { ConvexPolygon.of(slabs.flatMap { it.outline }) }

    val centre: Vec2 by lazy { Vec2((hull.minX + hull.maxX) / 2, (hull.minZ + hull.maxZ) / 2) }

    fun moved(by: Vec2) = copy(slabs = slabs.map { s -> s.map { it + by } })

    fun turned(yaw: Double) = centre.let { c -> copy(slabs = slabs.map { s -> s.map { (it - c).rotated(yaw) + c } }) }

    /** Gap to another obstacle, ignoring layers that never share a height. */
    fun gapTo(other: Obstacle): Double {
        var best = Double.MAX_VALUE
        for (a in slabs) for (b in other.slabs) {
            if (!a.sharesHeightWith(b.bottom, b.top)) continue
            for (p in a.parts) for (q in b.parts) best = min(best, gap(p, q))
        }
        return best
    }
}

/** A named place a person goes to: beside the bed, at the table, through the door. */
data class Place(val id: String, val name: String, val poses: List<Pose>, val obstacleId: String? = null)

/** A table top that is not an obstacle of its own. */
data class Surface(val id: String, val name: String, val outline: ConvexPolygon, val height: Double)

/** One level of floor and everything that stands on it. */
data class Room(
    val name: String,
    val floor: List<Vec2>,
    val obstacles: List<Obstacle>,
    val places: List<Place> = emptyList(),
    val surfaces: List<Surface> = emptyList(),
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
        if (obstacle.hull.points.any { !pointInOutline(it, floor) && distanceToOutline(it, floor) > tolerance }) return false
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
        val placed = part.outline.at(pose)
        for (slab in obstacle.slabs) {
            if (slab.top <= chair.climb || !slab.sharesHeightWith(part.bottom, part.top)) continue
            for (o in slab.parts) best = min(best, gap(o, placed))
        }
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
    for (part in obstacle.slabs.filter { it.top > chair.climb }.flatMap { it.parts }) {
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
