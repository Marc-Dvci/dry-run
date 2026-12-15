package io.github.marcdvci.dryrun.state

import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.wrapAngle
import kotlin.math.abs

/**
 * Plays the drive of a trip at an easy walking pace: slower where it is tight, and up to the thing that stops the
 * chair when it does not pass. From the seat it also turns more slowly, because the whole view turns with it.
 */
class Playback(result: TripResult, private val seated: Boolean = false) {
    private val poses: List<Pose> = result.drive?.poses.orEmpty()
    private val end: Int = result.stopsAt ?: (poses.size - 1)
    private val tight: List<Vec2> = result.squeezes.map { it.pose.position }
    private var at = 0.0

    val done: Boolean
        get() = at >= end

    /** The pose [seconds] later. */
    fun advance(seconds: Double): Pose {
        var left = seconds
        while (left > 0 && !done) {
            // One step of the drive at a time, because the next one may have another pace.
            val step = minOf(left, (at.toInt() + 1 - at) / pace())
            at = if (step < left) at.toInt() + 1.0 else at + step * pace()
            left -= step
        }
        at = at.coerceAtMost(end.toDouble())
        return pose()
    }

    /** Steps of the drive per second, here. */
    private fun pace(): Double {
        val i = at.toInt()
        val here = poses[i]
        val pace = if (tight.any { it.distanceTo(here.position) < NEAR }) POSES_PER_SECOND * CAREFUL else POSES_PER_SECOND
        val turn = if (i + 1 < poses.size) abs(wrapAngle(poses[i + 1].yaw - here.yaw)) else 0.0
        return if (seated && turn > 0) minOf(pace, GENTLE_TURN / turn) else pace
    }

    /** Between two poses of the drive, so the chair glides instead of stepping. */
    private fun pose(): Pose {
        val i = at.toInt()
        val a = poses[i]
        val b = poses.getOrNull(i + 1) ?: return a
        val t = at - i
        return Pose(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t, wrapAngle(a.yaw + wrapAngle(b.yaw - a.yaw) * t))
    }

    companion object {
        /** A drive has a pose every 2.5 cm, so this is 60 cm a second. */
        private const val POSES_PER_SECOND = 24.0
        private const val CAREFUL = 0.45
        private const val NEAR = 0.5

        /** The fastest the view turns when seated, in radians a second: 28 degrees. */
        const val GENTLE_TURN = 0.49
    }
}
