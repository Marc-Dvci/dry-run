package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The gap around a chair for every position and heading on a grid over the room.
 *
 * Each value is exact at its grid point: for a fixed heading, the gap between two convex shapes is the
 * distance from a point to their Minkowski difference. Values above [CAP] are stored as [CAP].
 */
class ClearanceMap
private constructor(
    val chair: Chair,
    val originX: Double,
    val originZ: Double,
    val cell: Double,
    val nx: Int,
    val nz: Int,
    val headings: Int,
    private val values: FloatArray,
) {
    val size
        get() = values.size

    private val layer = nx * nz

    fun index(h: Int, ix: Int, iz: Int) = h * layer + iz * nx + ix

    fun headingOf(index: Int) = index / layer

    fun ixOf(index: Int) = index % layer % nx

    fun izOf(index: Int) = index % layer / nx

    operator fun get(index: Int) = values[index]

    fun pose(index: Int) =
        Pose(
            originX + ixOf(index) * cell,
            originZ + izOf(index) * cell,
            wrapAngle(headingOf(index) * 2 * PI / headings),
        )

    /** The grid point nearest to [pose], or -1 when it lies off the map. */
    fun nearest(pose: Pose): Int {
        val ix = ((pose.x - originX) / cell).roundToInt()
        val iz = ((pose.z - originZ) / cell).roundToInt()
        if (ix !in 0 until nx || iz !in 0 until nz) return -1
        return index(headingIndex(pose.yaw), ix, iz)
    }

    fun headingIndex(yaw: Double) = Math.floorMod((yaw * headings / (2 * PI)).roundToInt(), headings)

    /** The gap at any pose, interpolated between the eight grid points around it. */
    fun sample(pose: Pose): Double {
        val fx = (pose.x - originX) / cell
        val fz = (pose.z - originZ) / cell
        if (fx < 0 || fz < 0 || fx > nx - 1 || fz > nz - 1) return -CAP
        val fh = ((pose.yaw * headings / (2 * PI)) % headings + headings) % headings
        val x0 = min(fx.toInt(), nx - 2)
        val z0 = min(fz.toInt(), nz - 2)
        val h0 = fh.toInt() % headings
        val h1 = (h0 + 1) % headings
        val tx = fx - x0
        val tz = fz - z0
        val th = fh - fh.toInt()
        fun plane(h: Int): Double {
            val a = values[index(h, x0, z0)] * (1 - tx) + values[index(h, x0 + 1, z0)] * tx
            val b = values[index(h, x0, z0 + 1)] * (1 - tx) + values[index(h, x0 + 1, z0 + 1)] * tx
            return a * (1 - tz) + b * tz
        }
        return plane(h0) * (1 - th) + plane(h1) * th
    }

    /** The best gap any heading gives at one floor cell. */
    fun bestAt(ix: Int, iz: Int): Float {
        var best = -Float.MAX_VALUE
        for (h in 0 until headings) best = max(best, values[index(h, ix, iz)])
        return best
    }

    /** The worst gap over all headings: at least zero means the chair can turn around here. */
    fun worstAt(ix: Int, iz: Int): Float {
        var worst = Float.MAX_VALUE
        for (h in 0 until headings) worst = min(worst, values[index(h, ix, iz)])
        return worst
    }

    /** This map with one more obstacle in the room. */
    fun plus(obstacle: Obstacle): ClearanceMap {
        val copy = ClearanceMap(chair, originX, originZ, cell, nx, nz, headings, values.copyOf())
        copy.stamp(obstacle)
        return copy
    }

    private fun stamp(o: Obstacle) {
        for (part in chair.parts) {
            val fixed = o.slabs.filter { it.top > chair.climb && it.sharesHeightWith(part.bottom, part.top) }.flatMap { it.parts }
            if (fixed.isEmpty()) continue
            // Headings never share a value, so they can be worked out side by side.
            java.util.stream.IntStream.range(0, headings).parallel().forEach { h ->
                val turned = part.outline.rotated(h * 2 * PI / headings)
                for (f in fixed) stamp(configurationObstacle(f, turned), h)
            }
        }
    }

    private fun stamp(c: ConvexPolygon, h: Int) {
        val n = c.points.size
        val px = DoubleArray(n) { c.points[it].x }
        val pz = DoubleArray(n) { c.points[it].z }
        val ex = DoubleArray(n) { c.points[(it + 1) % n].x - px[it] }
        val ez = DoubleArray(n) { c.points[(it + 1) % n].z - pz[it] }
        val len = DoubleArray(n) { max(norm(ex[it], ez[it]), EPS) }
        val x0 = max(0, floor((c.minX - CAP - originX) / cell).toInt())
        val x1 = min(nx - 1, ceil((c.maxX + CAP - originX) / cell).toInt())
        val z0 = max(0, floor((c.minZ - CAP - originZ) / cell).toInt())
        val z1 = min(nz - 1, ceil((c.maxZ + CAP - originZ) / cell).toInt())
        for (iz in z0..z1) {
            val z = originZ + iz * cell
            for (ix in x0..x1) {
                val x = originX + ix * cell
                val at = index(h, ix, iz)
                var half = -Double.MAX_VALUE
                for (i in 0 until n) {
                    val out = -(ex[i] * (z - pz[i]) - ez[i] * (x - px[i])) / len[i]
                    if (out > half) half = out
                }
                // The half-plane bound never exceeds the true distance, so this skips safely.
                if (half >= values[at]) continue
                var d = half
                if (half > 0 || n < 3) {
                    var best = Double.MAX_VALUE
                    for (i in 0 until n) {
                        val t = (((x - px[i]) * ex[i] + (z - pz[i]) * ez[i]) / (len[i] * len[i])).coerceIn(0.0, 1.0)
                        best = min(best, sq(x - px[i] - t * ex[i]) + sq(z - pz[i] - t * ez[i]))
                    }
                    d = sqrt(best)
                }
                if (d < values[at]) values[at] = d.toFloat()
            }
        }
    }

    companion object {
        /** Gaps are tracked up to this far; anything wider is simply comfortable. */
        const val CAP = 0.30
        const val CELL = 0.05
        const val HEADINGS = 72

        fun build(
            room: Room,
            chair: Chair,
            cell: Double = CELL,
            headings: Int = HEADINGS,
            skip: Set<String> = emptySet(),
        ) = build(room, chair, room.minX, room.maxX, room.minZ, room.maxZ, cell, headings, skip)

        fun build(
            room: Room,
            chair: Chair,
            minX: Double,
            maxX: Double,
            minZ: Double,
            maxZ: Double,
            cell: Double,
            headings: Int,
            skip: Set<String> = emptySet(),
        ): ClearanceMap {
            val nx = ceil((maxX - minX) / cell).toInt() + 1
            val nz = ceil((maxZ - minZ) / cell).toInt() + 1
            val map =
                ClearanceMap(
                    chair,
                    minX,
                    minZ,
                    cell,
                    nx,
                    nz,
                    headings,
                    FloatArray(nx * nz * headings) { CAP.toFloat() },
                )
            for (iz in 0 until nz) for (ix in 0 until nx) {
                val p = Vec2(minX + ix * cell, minZ + iz * cell)
                if (!pointInOutline(p, room.floor)) {
                    val d = -distanceToOutline(p, room.floor).toFloat()
                    for (h in 0 until headings) map.values[map.index(h, ix, iz)] = d
                }
            }
            map.stamp(Obstacle("all", Kind.OTHER, room.edges.flatMap { it.slabs } + room.obstacles.filter { it.id !in skip }.flatMap { it.slabs }))
            return map
        }
    }
}
