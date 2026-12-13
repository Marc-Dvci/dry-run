package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeometryTest {
    private val unit = ConvexPolygon.rectangle(Vec2.ZERO, 1.0, 1.0)

    @Test
    fun `a chair facing ahead looks toward minus z`() {
        val p = Pose(0.0, 0.0, 0.0)
        assertEquals(Vec2(0.0, -1.0), Vec2(p.forward.x + 0.0, p.forward.z))
        assertEquals(1.0, p.right.x, 1e-12)
    }

    @Test
    fun `a quarter turn to the left faces minus x`() {
        val p = Pose(0.0, 0.0, PI / 2)
        assertEquals(-1.0, p.forward.x, 1e-12)
        assertEquals(0.0, p.forward.z, 1e-12)
    }

    @Test
    fun `local ahead and the forward vector agree at every heading`() {
        for (d in 0 until 360 step 7) {
            val p = Pose(1.0, 2.0, Math.toRadians(d.toDouble()))
            val ahead = p.toWorld(Vec2(0.0, -1.0)) - p.position
            assertEquals(0.0, (ahead - p.forward).length(), 1e-12)
        }
    }

    @Test
    fun `yawToward points the chair at its target`() {
        val from = Vec2(1.0, 1.0)
        for (t in listOf(Vec2(3.0, 1.0), Vec2(1.0, -4.0), Vec2(-2.0, 5.0))) {
            val f = Pose(from.x, from.z, yawToward(from, t)).forward
            assertEquals(1.0, f.dot((t - from).normalized()), 1e-12)
        }
    }

    @Test
    fun `signed distance is positive outside, zero on the edge and negative inside`() {
        assertEquals(0.5, unit.signedDistance(Vec2(1.0, 0.0)), 1e-12)
        assertEquals(0.0, unit.signedDistance(Vec2(0.5, 0.2)), 1e-12)
        assertEquals(-0.5, unit.signedDistance(Vec2.ZERO), 1e-12)
        assertEquals(hypot(0.5, 0.5), unit.signedDistance(Vec2(1.0, 1.0)), 1e-12)
    }

    @Test
    fun `the gap between two squares is the space between them`() {
        assertEquals(0.3, gap(unit, unit.translated(Vec2(1.3, 0.0))), 1e-9)
        assertEquals(-0.2, gap(unit, unit.translated(Vec2(0.8, 0.0))), 1e-9)
    }

    @Test
    fun `the gap does not depend on which shape is asked first`() {
        val r = Random(7)
        repeat(200) {
            val a = randomShape(r)
            val b = randomShape(r)
            assertEquals(gap(a, b), gap(b, a), 1e-9)
        }
    }

    @Test
    fun `the gap matches a brute-force measurement between the outlines`() {
        val r = Random(11)
        repeat(300) {
            val a = randomShape(r)
            val b = randomShape(r).translated(Vec2(4.0, 0.0))
            var brute = Double.MAX_VALUE
            fun scan(p: ConvexPolygon, q: ConvexPolygon) {
                for (v in p.points) for (i in q.points.indices) {
                    brute = minOf(brute, distanceToSegment(v, q.points[i], q.points[(i + 1) % q.points.size]))
                }
            }
            scan(a, b)
            scan(b, a)
            assertEquals(brute, gap(a, b), 1e-9)
        }
    }

    @Test
    fun `a wall seen from above is a segment and still has a distance`() {
        val wall = ConvexPolygon.segment(Vec2(-1.0, 0.0), Vec2(1.0, 0.0))
        assertEquals(0.4, wall.signedDistance(Vec2(0.0, 0.4)), 1e-12)
        assertEquals(0.5, gap(wall, unit.translated(Vec2(0.0, 1.0))), 1e-9)
    }

    @Test
    fun `triangles of an L-shaped outline cover its area exactly`() {
        val l = listOf(Vec2(0.0, 0.0), Vec2(3.0, 0.0), Vec2(3.0, 1.0), Vec2(1.0, 1.0), Vec2(1.0, 2.0), Vec2(0.0, 2.0))
        assertFalse(isConvex(l))
        for (ring in listOf(l, l.reversed())) {
            val parts = triangulate(ring)
            assertEquals(abs(signedArea(l)), parts.sumOf { it.area() }, 1e-9)
            assertFalse(parts.any { it.contains(Vec2(2.0, 1.5)) })
        }
    }

    @Test
    fun `a point is inside an outline only when it is`() {
        val l = listOf(Vec2(0.0, 0.0), Vec2(3.0, 0.0), Vec2(3.0, 1.0), Vec2(1.0, 1.0), Vec2(1.0, 2.0), Vec2(0.0, 2.0))
        assertTrue(pointInOutline(Vec2(0.5, 1.5), l))
        assertFalse(pointInOutline(Vec2(2.0, 1.5), l))
    }

    @Test
    fun `angles wrap to one turn`() {
        assertEquals(PI, wrapAngle(3 * PI), 1e-9)
        assertEquals(-PI / 2, wrapAngle(3 * PI / 2), 1e-9)
    }

    private fun randomShape(r: Random) =
        ConvexPolygon.of(List(3 + r.nextInt(6)) { Vec2(r.nextDouble(-1.0, 1.0), r.nextDouble(-1.0, 1.0)) })

    @Test
    fun `from a pose, what is ahead in the room is ahead of the person`() {
        val pose = Pose(1.5, -2.0, 0.7)
        val seen = pose.inverse()
        fun fromSeat(p: Vec2) = p.rotated(seen.yaw) + seen.position
        val ahead = fromSeat(pose.position + pose.forward * 3.0)
        assertEquals(0.0, ahead.x, 1e-9)
        assertEquals(-3.0, ahead.z, 1e-9)
        assertEquals(0.0, fromSeat(pose.position).length(), 1e-9)
        assertEquals(2.0, fromSeat(pose.position + pose.right * 2.0).x, 1e-9)
    }
}
