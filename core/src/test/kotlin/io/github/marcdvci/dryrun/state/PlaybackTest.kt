package io.github.marcdvci.dryrun.state

import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Drive
import io.github.marcdvci.dryrun.core.Place
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.Trip
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.wrapAngle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class PlaybackTest {
    private val trip = Trip(Place("a", "Door", emptyList()), Place("b", "Bed", emptyList()))

    /** Two metres straight ahead, then a quarter turn on the spot, in the steps the planner makes. */
    private val poses = (0..80).map { Pose(0.0, -it * 0.025, 0.0) } + (1..48).map { Pose(0.0, -2.0, Math.toRadians(it * 1.875)) }

    private fun result(squeezes: List<Squeeze> = emptyList(), stopsAt: Int? = null) =
        TripResult(trip, if (stopsAt == null) Verdict.CLEAR else Verdict.STUCK, 0.1, Drive(poses, 2.0, 1.57, 0), squeezes, stopsAt)

    /** Plays to the end, a frame at a time, and returns every pose and the seconds it took. */
    private fun play(p: Playback): Pair<List<Pose>, Double> {
        val seen = ArrayList<Pose>()
        var frames = 0
        while (!p.done) {
            seen.add(p.advance(FRAME))
            check(++frames < 10_000) { "It never ends" }
        }
        return seen to frames * FRAME
    }

    @Test
    fun `a drive is played to its last pose at an easy walking pace`() {
        val (seen, seconds) = play(Playback(result()))
        assertEquals(poses.last(), seen.last())
        val straight = seen.count { it.yaw == 0.0 } * FRAME
        assertEquals(0.6, 2.0 / straight, 0.05)
        assertTrue(seconds in 4.5..6.5) { "Took $seconds s" }
    }

    @Test
    fun `the chair glides, a little further each frame`() {
        val (seen, _) = play(Playback(result()))
        seen.zipWithNext { a, b -> assertTrue(a.position.distanceTo(b.position) < 0.02 && abs(wrapAngle(b.yaw - a.yaw)) < 0.03) }
    }

    @Test
    fun `it slows down where it is tight`() {
        val spot = Squeeze(Pose(0.0, -1.0, 0.0), Verdict.TIGHT, 0.02, emptyList(), null, 0.05)
        assertTrue(play(Playback(result(listOf(spot)))).second > play(Playback(result())).second + 1.5)
    }

    @Test
    fun `it stops where the chair is stuck and goes no further`() {
        val p = Playback(result(stopsAt = 30))
        assertEquals(poses[30], play(p).first.last())
        assertTrue(p.done)
        assertEquals(poses[30], p.advance(1.0))
    }

    @Test
    fun `from the seat the view never turns faster than 28 degrees a second`() {
        val (seen, _) = play(Playback(result(), seated = true))
        val fastest = seen.zipWithNext { a, b -> abs(wrapAngle(b.yaw - a.yaw)) / FRAME }.max()
        assertTrue(Math.toDegrees(fastest) < 28.5) { "Turns at ${Math.toDegrees(fastest)} degrees a second" }
    }

    @Test
    fun `a trip without a drive is over before it starts`() {
        assertTrue(Playback(TripResult(trip, Verdict.STUCK, -1.0, null, emptyList())).done)
        assertFalse(Playback(result()).done)
    }

    private companion object {
        const val FRAME = 1 / 72.0
    }
}
