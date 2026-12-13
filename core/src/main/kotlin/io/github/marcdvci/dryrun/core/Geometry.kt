package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A point on the floor, in metres. The axes follow the PICO Stage: [x] points right and [z] points
 * toward the viewer, so "ahead" is -z.
 */
data class Vec2(val x: Double, val z: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, z + o.z)

    operator fun minus(o: Vec2) = Vec2(x - o.x, z - o.z)

    operator fun times(k: Double) = Vec2(x * k, z * k)

    operator fun unaryMinus() = Vec2(-x, -z)

    fun dot(o: Vec2) = x * o.x + z * o.z

    /** Cross product of the two floor vectors; its sign tells which side [o] lies on. */
    fun cross(o: Vec2) = x * o.z - z * o.x

    fun length() = hypot(x, z)

    fun distanceTo(o: Vec2) = hypot(x - o.x, z - o.z)

    fun normalized(): Vec2 = length().let { if (it < EPS) Vec2(0.0, 0.0) else Vec2(x / it, z / it) }

    /** Turns the vector by [yaw] radians about the vertical axis, the way a Stage entity turns. */
    fun rotated(yaw: Double): Vec2 {
        val c = cos(yaw)
        val s = sin(yaw)
        return Vec2(x * c + z * s, -x * s + z * c)
    }

    companion object {
        val ZERO = Vec2(0.0, 0.0)
    }
}

internal const val EPS = 1e-9

/** A position on the floor and a heading. At [yaw] 0 the chair faces -z. */
data class Pose(val x: Double, val z: Double, val yaw: Double) {
    val position
        get() = Vec2(x, z)

    val forward
        get() = Vec2(-sin(yaw), -cos(yaw))

    val right
        get() = Vec2(cos(yaw), -sin(yaw))

    /** Where the origin of the floor is, and how it lies, for someone at this pose. */
    fun inverse() = (-position).rotated(-yaw).let { Pose(it.x, it.z, -yaw) }

    fun toWorld(local: Vec2): Vec2 = local.rotated(yaw) + position
}

/** Wraps an angle to (-pi, pi]. */
fun wrapAngle(a: Double): Double {
    var r = a % (2 * PI)
    if (r <= -PI) r += 2 * PI
    if (r > PI) r -= 2 * PI
    return r
}

/** The yaw that makes a chair at [from] look toward [to]. */
fun yawToward(from: Vec2, to: Vec2): Double {
    val d = to - from
    return kotlin.math.atan2(-d.x, -d.z)
}

/** Distance from [p] to the segment [a]-[b]. */
fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Double = p.distanceTo(closestOnSegment(p, a, b))

/** The point of the segment [a]-[b] closest to [p]. */
fun closestOnSegment(p: Vec2, a: Vec2, b: Vec2): Vec2 {
    val ab = b - a
    val len2 = ab.dot(ab)
    if (len2 < EPS) return a
    val t = ((p - a).dot(ab) / len2).coerceIn(0.0, 1.0)
    return a + ab * t
}

/**
 * A convex outline, stored so that its signed area is positive. One point and two points are allowed:
 * a wall seen from above is a segment.
 */
class ConvexPolygon private constructor(val points: List<Vec2>) {
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val minZ = points.minOf { it.z }
    val maxZ = points.maxOf { it.z }

    val centre: Vec2
        get() = points.reduce { a, b -> a + b } * (1.0 / points.size)

    fun area(): Double = signedArea(points)

    fun translated(d: Vec2) = ConvexPolygon(points.map { it + d })

    /** Turns the outline about [pivot]. */
    fun rotated(yaw: Double, pivot: Vec2 = Vec2.ZERO) = of(points.map { (it - pivot).rotated(yaw) + pivot })

    fun at(pose: Pose) = of(points.map { pose.toWorld(it) })

    fun contains(p: Vec2) = signedDistance(p) <= EPS

    /** Positive outside, zero on the edge, negative inside. Exact for a convex outline. */
    fun signedDistance(p: Vec2): Double {
        if (points.size == 1) return p.distanceTo(points[0])
        var outside = Double.MAX_VALUE
        var deepest = -Double.MAX_VALUE
        var inside = points.size > 2
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            outside = min(outside, distanceToSegment(p, a, b))
            if (points.size > 2) {
                val e = (b - a).normalized()
                // Positive area means the inside is on the side where the cross product is positive.
                val out = -e.cross(p - a)
                if (out > 0) inside = false
                deepest = max(deepest, out)
            }
        }
        return if (inside) deepest else outside
    }

    override fun equals(other: Any?) = other is ConvexPolygon && other.points == points

    override fun hashCode() = points.hashCode()

    override fun toString() = "ConvexPolygon$points"

    companion object {
        /** The convex hull of [pts]. */
        fun of(pts: List<Vec2>): ConvexPolygon {
            require(pts.isNotEmpty()) { "An outline needs at least one point" }
            return ConvexPolygon(hull(pts))
        }

        fun of(vararg pts: Vec2) = of(pts.toList())

        fun rectangle(centre: Vec2, width: Double, depth: Double, yaw: Double = 0.0): ConvexPolygon {
            val w = width / 2
            val d = depth / 2
            return of(
                listOf(Vec2(-w, -d), Vec2(w, -d), Vec2(w, d), Vec2(-w, d)).map { it.rotated(yaw) + centre }
            )
        }

        fun segment(a: Vec2, b: Vec2) = of(a, b)

        private fun snap(v: Double) = Math.rint(v * 1e9) / 1e9 + 0.0

        /** Andrew's monotone chain, returned with a positive signed area. */
        private fun hull(input: List<Vec2>): List<Vec2> {
            // Corners that differ only by rounding noise would be sorted in the wrong order and lost.
            val pts = input.map { Vec2(snap(it.x), snap(it.z)) }.distinct().sortedWith(compareBy({ it.x }, { it.z }))
            if (pts.size < 3) return pts
            val chain = ArrayList<Vec2>(pts.size * 2)
            fun push(p: Vec2, floor: Int) {
                while (
                    chain.size >= floor + 2 &&
                        (chain[chain.size - 1] - chain[chain.size - 2]).cross(p - chain[chain.size - 1]) <= 1e-12
                ) {
                    chain.removeAt(chain.size - 1)
                }
                chain.add(p)
            }
            pts.forEach { push(it, 0) }
            val lower = chain.size - 1
            for (i in pts.size - 2 downTo 0) push(pts[i], lower)
            chain.removeAt(chain.size - 1)
            return chain
        }
    }
}

/** Shoelace area; positive for the orientation used by [ConvexPolygon]. */
fun signedArea(points: List<Vec2>): Double {
    var s = 0.0
    for (i in points.indices) s += points[i].cross(points[(i + 1) % points.size])
    return s / 2
}

/** Minkowski sum of two convex outlines. */
fun minkowskiSum(a: ConvexPolygon, b: ConvexPolygon): ConvexPolygon {
    val out = ArrayList<Vec2>(a.points.size * b.points.size)
    for (p in a.points) for (q in b.points) out.add(p + q)
    return ConvexPolygon.of(out)
}

/**
 * The set of positions where [moving], at a fixed heading, would touch [fixed]. The signed distance from a
 * position to this outline is exactly the gap between the two shapes (negative: how deep they overlap).
 */
fun configurationObstacle(fixed: ConvexPolygon, moving: ConvexPolygon): ConvexPolygon =
    minkowskiSum(fixed, ConvexPolygon.of(moving.points.map { -it }))

/** Gap between two convex outlines, negative when they overlap. */
fun gap(a: ConvexPolygon, b: ConvexPolygon): Double = configurationObstacle(a, b).signedDistance(Vec2.ZERO)

/** The two closest points of two outlines that do not overlap. */
fun closestPoints(a: ConvexPolygon, b: ConvexPolygon): Pair<Vec2, Vec2> {
    var best = a.points[0] to b.points[0]
    var distance = Double.MAX_VALUE
    fun look(from: ConvexPolygon, to: ConvexPolygon, swap: Boolean) {
        for (p in from.points) for (i in to.points.indices) {
            val q = closestOnSegment(p, to.points[i], to.points[(i + 1) % to.points.size])
            val d = p.distanceTo(q)
            if (d < distance) {
                distance = d
                best = if (swap) q to p else p to q
            }
        }
    }
    look(a, b, false)
    look(b, a, true)
    return best
}

/** Ray-casting test for any simple outline, convex or not. */
fun pointInOutline(p: Vec2, outline: List<Vec2>): Boolean {
    var inside = false
    var j = outline.size - 1
    for (i in outline.indices) {
        val a = outline[i]
        val b = outline[j]
        if ((a.z > p.z) != (b.z > p.z) && p.x < (b.x - a.x) * (p.z - a.z) / (b.z - a.z) + a.x) inside = !inside
        j = i
    }
    return inside
}

/** Splits a simple outline into triangles (ear clipping), so that any shape becomes convex parts. */
fun triangulate(outline: List<Vec2>): List<ConvexPolygon> {
    val pts = outline.filterIndexed { i, p -> p.distanceTo(outline[(i + 1) % outline.size]) > 1e-6 }
    if (pts.size < 3) return if (pts.isEmpty()) emptyList() else listOf(ConvexPolygon.of(pts))
    val ring = (if (signedArea(pts) > 0) pts else pts.reversed()).toMutableList()
    val out = ArrayList<ConvexPolygon>()
    var guard = ring.size * ring.size
    while (ring.size > 3 && guard-- > 0) {
        var clipped = false
        for (i in ring.indices) {
            val a = ring[(i + ring.size - 1) % ring.size]
            val b = ring[i]
            val c = ring[(i + 1) % ring.size]
            val turn = (b - a).cross(c - b)
            if (turn <= 1e-12) {
                if (abs(turn) <= 1e-12) {
                    ring.removeAt(i)
                    clipped = true
                    break
                }
                continue
            }
            val ear = ConvexPolygon.of(a, b, c)
            if (ring.none { it != a && it != b && it != c && ear.signedDistance(it) < -1e-9 }) {
                out.add(ear)
                ring.removeAt(i)
                clipped = true
                break
            }
        }
        if (!clipped) break
    }
    if (ring.size >= 3) out.add(ConvexPolygon.of(ring))
    return out
}

/** True when every corner of [outline] turns the same way. */
fun isConvex(outline: List<Vec2>): Boolean {
    if (outline.size < 4) return true
    var sign = 0.0
    for (i in outline.indices) {
        val a = outline[i]
        val b = outline[(i + 1) % outline.size]
        val c = outline[(i + 2) % outline.size]
        val t = (b - a).cross(c - b)
        if (abs(t) < 1e-9) continue
        if (sign == 0.0) sign = t else if (sign * t < 0) return false
    }
    return true
}

/**
 * Covers any simple outline with convex pieces: the hull when the outline nearly fills it, otherwise
 * triangles, joined again wherever two neighbours still make a convex shape.
 */
fun convexParts(outline: List<Vec2>): List<ConvexPolygon> {
    val hull = ConvexPolygon.of(outline)
    if (isConvex(outline) || abs(signedArea(outline)) > hull.area() * NEARLY_CONVEX) return listOf(hull)
    val parts = triangulate(outline).toMutableList()
    var joined = true
    while (joined) {
        joined = false
        search@ for (i in parts.indices) for (j in i + 1 until parts.size) {
            val a = parts[i]
            val b = parts[j]
            if (a.minX > b.maxX + 1e-6 || b.minX > a.maxX + 1e-6 || a.minZ > b.maxZ + 1e-6 || b.minZ > a.maxZ + 1e-6) continue
            val both = ConvexPolygon.of(a.points + b.points)
            if (both.area() > a.area() + b.area() + FILLED_IN) continue
            parts[i] = both
            parts.removeAt(j)
            joined = true
            break@search
        }
    }
    return parts
}

private const val NEARLY_CONVEX = 0.965

/** Floor a join may wrongly cover, in square metres: a triangle of 2 by 2 centimetres. */
private const val FILLED_IN = 2e-4

internal fun sq(v: Double) = v * v

internal fun norm(x: Double, z: Double) = sqrt(x * x + z * z)
