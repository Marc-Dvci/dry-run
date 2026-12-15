package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.ConvexPolygon
import io.github.marcdvci.dryrun.core.Finish
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Reach
import io.github.marcdvci.dryrun.core.ScanPiece
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Vec3
import io.github.marcdvci.dryrun.core.clip
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Collects triangles and turns them into one mesh. Heights are metres over the floor. With a [span], the metres that one
 * picture of a material covers, each corner also knows where it lies on that material, and how high it is.
 */
class MeshSketch(private val span: Double? = null) {
    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val indices = ArrayList<Int>()
    private val cloth = ArrayList<Vector2>()
    private val heights = ArrayList<Vector2>()

    val isEmpty
        get() = indices.isEmpty()

    private fun corner(p: Vector3, n: Vector3): Int {
        positions.add(p)
        normals.add(n)
        if (span != null) {
            // Laid from above on what is level, hung from the ceiling on what stands.
            val flat = abs(n.y) > 0.7f
            val along = if (flat) p.x else (p.z * n.x - p.x * n.z) / hypot(n.x, n.z)
            cloth.add(Vector2(along / span.toFloat(), (if (flat) p.z else -p.y) / span.toFloat()))
            heights.add(Vector2(0.5f, (p.y / ROOM_HEIGHT).coerceIn(0.01f, 0.99f)))
        }
        return positions.size - 1
    }

    fun triangle(a: Vector3, b: Vector3, c: Vector3) {
        val n = Vector3.cross(b - a, c - a)
        if (n.length() < 1e-12f) return
        val unit = n.normalize()
        indices.add(corner(a, unit))
        indices.add(corner(b, unit))
        indices.add(corner(c, unit))
    }

    /** A flat convex shape that faces up. */
    fun flat(points: List<Vec2>, height: Double) {
        val shape = ConvexPolygon.of(points).points
        for (i in 1 until shape.size - 1) {
            triangle(shape[0].at(height), shape[i + 1].at(height), shape[i].at(height))
        }
    }

    /** A strip of tape from [a] to [b], with the torn zigzag ends of cloth tape. */
    fun tape(a: Vec2, b: Vec2, width: Double, height: Double) {
        val length = a.distanceTo(b)
        if (length < 1e-4) return
        val along = (b - a).normalized()
        val side = Vec2(-along.z, along.x) * (width / 2)
        val teeth = 4
        val bite = width * 0.12
        val left = ArrayList<Vec2>()
        val right = ArrayList<Vec2>()
        for (i in 0..teeth) {
            val across = side * (1 - 2.0 * i / teeth)
            val nick = if (i % 2 == 0) 0.0 else bite
            left.add(a + across + along * nick)
            right.add(b + across - along * nick)
        }
        for (i in 0 until teeth) {
            triangle(left[i].at(height), right[i].at(height), right[i + 1].at(height))
            triangle(left[i].at(height), right[i + 1].at(height), left[i + 1].at(height))
        }
    }

    /** A straight line with square ends. */
    fun strip(a: Vec2, b: Vec2, width: Double, height: Double) {
        val along = (b - a).normalized()
        val side = Vec2(-along.z, along.x) * (width / 2)
        flat(listOf(a + side, a - side, b - side, b + side), height)
    }

    /** Tape round a closed outline. Strips overlap at the corners, as they do when laid by hand. */
    fun outline(points: List<Vec2>, width: Double, height: Double) {
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val over = (b - a).normalized() * (width / 2)
            tape(a - over, b + over, width, height + i % 2 * 0.0004)
        }
    }

    /** Short pieces of tape along a route. */
    fun dashes(route: List<Pose>, width: Double, dash: Double, space: Double, height: Double) {
        var travelled = 0.0
        var from: Vec2? = null
        route.zipWithNext { p, q ->
            val before = travelled
            travelled += p.position.distanceTo(q.position)
            val period = dash + space
            val on = before % period < dash
            if (on && from == null) from = p.position
            val ends = !on || travelled % period >= dash || travelled - before > period
            if (from != null && ends) {
                if (from!!.distanceTo(q.position) > width * 0.6) tape(from!!, q.position, width, height)
                from = null
            }
        }
    }

    /** Two crossed strips: the mark for a spot where the chair does not pass. */
    fun cross(centre: Vec2, size: Double, width: Double, height: Double) {
        val d = size / 2
        tape(centre + Vec2(-d, -d), centre + Vec2(d, d), width, height)
        tape(centre + Vec2(-d, d), centre + Vec2(d, -d), width, height + 0.0006)
    }

    fun ring(centre: Vec2, radius: Double, width: Double, height: Double, sides: Int = 40) {
        for (i in 0 until sides) {
            val a = Vec2(0.0, -1.0).rotated(2 * Math.PI * i / sides)
            val b = Vec2(0.0, -1.0).rotated(2 * Math.PI * (i + 1) / sides)
            val (ai, ao) = centre + a * (radius - width / 2) to centre + a * (radius + width / 2)
            val (bi, bo) = centre + b * (radius - width / 2) to centre + b * (radius + width / 2)
            flat(listOf(ai, ao, bo, bi), height)
        }
    }

    /** The floor a chair can reach, one quad per run of cells. */
    fun reach(reach: Reach, state: Byte, height: Double) {
        val m = reach.map
        val h = m.cell / 2
        for (iz in 0 until m.nz) {
            var ix = 0
            while (ix < m.nx) {
                if (reach.cells[iz * m.nx + ix] != state) {
                    ix++
                    continue
                }
                val first = ix
                while (ix < m.nx && reach.cells[iz * m.nx + ix] == state) ix++
                val x0 = m.originX + first * m.cell - h
                val x1 = m.originX + (ix - 1) * m.cell + h
                val z = m.originZ + iz * m.cell
                flat(listOf(Vec2(x0, z - h), Vec2(x1, z - h), Vec2(x1, z + h), Vec2(x0, z + h)), height)
            }
        }
    }

    /** A scanned object as it is, or only what [finish] covers, cut off above [ceiling] so one can look into the model. */
    fun scan(piece: ScanPiece, floor: Double, ceiling: Double, finish: Finish? = null) {
        piece.forEachFinished { a, b, c, f ->
            if (finish != null && f != finish) return@forEachFinished
            if (a.y <= floor + ceiling && b.y <= floor + ceiling && c.y <= floor + ceiling) {
                triangle(a.over(floor), b.over(floor), c.over(floor))
            } else {
                val cut = clip(listOf(a, b, c), floor - 1.0, floor + ceiling)
                for (i in 1 until cut.size - 1) triangle(cut[0].over(floor), cut[i].over(floor), cut[i + 1].over(floor))
            }
        }
    }

    /** An upright board from [a] to [b], between two heights. */
    fun slab(a: Vec2, b: Vec2, thickness: Double, bottom: Double, top: Double) {
        val along = (b - a).normalized()
        val side = Vec2(-along.z, along.x) * (thickness / 2)
        val ring = listOf(a + side, a - side, b - side, b + side)
        flat(ring, top)
        for (i in ring.indices) upright(ring[i], ring[(i + 1) % 4], bottom, top)
    }

    /** An upright rectangle from [a] to [b]. */
    fun upright(a: Vec2, b: Vec2, bottom: Double, top: Double) {
        triangle(a.at(bottom), a.at(top), b.at(top))
        triangle(a.at(bottom), b.at(top), b.at(bottom))
    }

    /** A solid block on the floor. A line, such as a scanned wall surface, is given [thickness]. */
    fun block(shape: ConvexPolygon, height: Double, thickness: Double) {
        val p = shape.points
        val solid =
            if (p.size > 2) p
            else {
                val side = (p.last() - p.first()).normalized().let { Vec2(-it.z, it.x) } * (thickness / 2)
                val over = (p.last() - p.first()).normalized() * (thickness / 2)
                ConvexPolygon.of(p.first() - over + side, p.first() - over - side, p.last() + over + side, p.last() + over - side).points
            }
        flat(solid, height)
        for (i in solid.indices) {
            val a = solid[i]
            val b = solid[(i + 1) % solid.size]
            triangle(a.at(0.0), a.at(height), b.at(height))
            triangle(a.at(0.0), b.at(height), b.at(0.0))
        }
    }

    fun build(name: String): MeshResource? {
        if (isEmpty) return null
        val model = MeshModel(positions, indices, normals, uv0 = cloth.takeIf { span != null }, uv1 = heights.takeIf { span != null })
        return MeshResource.createWithMeshModel(model, bounds(), name)
    }

    /** The box round everything, which the renderer uses to skip what is out of view. */
    private fun bounds(): BoundingBox {
        val low = Vector3(positions.minOf { it.x }, positions.minOf { it.y }, positions.minOf { it.z })
        val high = Vector3(positions.maxOf { it.x }, positions.maxOf { it.y }, positions.maxOf { it.z })
        // Tape is flat, and a box without height counts as empty.
        return BoundingBox(center = (low + high) * 0.5f, halfExtent = (high - low) * 0.5f + Vector3(0f, 0.001f, 0f))
    }

    companion object {
        /** The height at which the shading of a wall ends. */
        const val ROOM_HEIGHT = 2.5f
    }
}

internal fun Vec2.at(height: Double) = Vector3(x.toFloat(), height.toFloat(), z.toFloat())

private fun Vec3.over(floor: Double) = Vector3(x.toFloat(), (y - floor).toFloat(), z.toFloat())
