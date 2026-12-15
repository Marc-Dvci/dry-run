package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PusherTest {
    private val chair = Chair.STANDARD
    private val open = Room("open", Rooms.box(8.0, 8.0), emptyList())
    private val middle = Pose(4.0, 4.0, 0.0)
    private val front = Vec2(0.0, -0.6)

    @Test
    fun `a straight pull rolls the chair straight`() {
        val p = Pusher(chair, open).push(middle, front, Vec2(0.0, -0.3))
        assertEquals(3.7, p.pose.z, 1e-6)
        assertEquals(4.0, p.pose.x, 1e-6)
        assertEquals(0.3, p.rolled, 1e-6)
        assertFalse(p.blocked)
    }

    @Test
    fun `a pull to the right at the front turns the chair right, on the spot`() {
        val p = Pusher(chair, open).push(middle, front, Vec2(0.1, 0.0))
        assertTrue(p.pose.yaw < 0) { "Turned ${p.pose.yaw}" }
        assertEquals(0.1 / 0.6, abs(p.pose.yaw), 0.01)
        assertEquals(0.0, p.pose.position.distanceTo(middle.position), 0.01)
    }

    @Test
    fun `the held point follows the hand`() {
        for (drag in listOf(Vec2(0.05, -0.10), Vec2(-0.08, 0.02), Vec2(0.03, 0.09))) {
            val before = middle.toWorld(front)
            val after = Pusher(chair, open).push(middle, front, drag).pose.toWorld(front)
            assertEquals(0.0, (after - (before + drag)).length(), 0.012)
        }
    }

    @Test
    fun `the chair never slides sideways`() {
        var pose = middle
        val pusher = Pusher(chair, open)
        repeat(60) { i ->
            val next = pusher.push(pose, front, Vec2(0.01 * (i % 3), -0.008)).pose
            val d = next.position - pose.position
            assertTrue(abs(d.dot(Pose(0.0, 0.0, (pose.yaw + next.yaw) / 2).right)) < 1e-3)
            pose = next
        }
    }

    @Test
    fun `both rims together roll the chair straight, one alone turns it about the other wheel`() {
        val both = Pusher(chair, open).wheel(middle, 0.2, 0.2, chair.track)
        assertEquals(3.8, both.pose.z, 1e-6)
        assertEquals(0.0, both.turned, 1e-9)
        val one = Pusher(chair, open).wheel(middle, 0.0, 0.1, chair.track)
        assertEquals(0.1 / chair.track, one.pose.yaw, 1e-6)
        val still = Vec2(-chair.track / 2, 0.0)
        assertEquals(0.0, one.pose.toWorld(still).distanceTo(middle.toWorld(still)), 0.002)
    }

    @Test
    fun `rims pushed opposite ways turn the chair on the spot`() {
        val p = Pusher(chair, open).wheel(middle, -0.1, 0.1, chair.track)
        assertEquals(0.0, p.pose.position.distanceTo(middle.position), 1e-6)
        assertEquals(0.2 / chair.track, p.pose.yaw, 1e-6)
    }

    @Test
    fun `it stops at a wall and names it`() {
        val room = Room("wall", Rooms.box(8.0, 8.0), listOf(Rooms.block("wall", 2.0, 2.0, 6.0, 2.2, Kind.WALL, 2.4)))
        val p = Pusher(chair, room).push(middle, front, Vec2(0.0, -0.6)).let { Pusher(chair, room).push(it.pose, front, Vec2(0.0, -0.6)) }
        val p2 = Pusher(chair, room).push(p.pose, front, Vec2(0.0, -0.6))
        val last = Pusher(chair, room).push(p2.pose, front, Vec2(0.0, -0.6))
        assertTrue(last.blocked)
        assertEquals("wall", last.blockedBy.first().obstacle.id)
        assertEquals(0.0, clearance(chair, last.pose, room), 0.012)
        assertTrue(clearance(chair, last.pose, room) >= 0)
    }

    @Test
    fun `a chair that starts overlapping something can still be pulled out`() {
        val room = Room("in", Rooms.box(8.0, 8.0), listOf(Rooms.block("crate", 3.5, 2.9, 4.5, 3.4)))
        assertTrue(clearance(chair, middle, room) < 0)
        val p = Pusher(chair, room).push(middle, front, Vec2(0.0, 0.4))
        assertTrue(p.pose.z > 4.3)
    }

    @Test
    fun `wheels turn by the distance they roll`() {
        assertEquals(WheelTravel(0.2, 0.2), WheelTravel.of(0.2, 0.0, 0.57))
        val spin = WheelTravel.of(0.0, PI / 2, 0.57)
        assertEquals(-spin.left, spin.right, 1e-12)
        assertEquals(PI / 2 * 0.57 / 2, spin.right, 1e-12)
    }

    @Test
    fun `castors trail the way the chair goes`() {
        val stem = Vec2(0.22, -0.36)
        assertEquals(0.0, castorYaw(stem, 0.1, 0.0, 0.4), 1e-9)
        assertEquals(PI, abs(castorYaw(stem, -0.1, 0.0, 0.4)), 1e-9)
        // Turning left on the spot swings the front castors to the left.
        assertTrue(castorYaw(stem, 0.0, 0.2, 0.0) > 0.3)
    }
}
