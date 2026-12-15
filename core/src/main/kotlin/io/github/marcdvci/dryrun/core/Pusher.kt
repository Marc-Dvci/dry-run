package io.github.marcdvci.dryrun.core

import kotlin.math.abs
import kotlin.math.ceil

/** Where the chair is after a push, and what stopped it, if anything did. */
data class Push(val pose: Pose, val rolled: Double, val turned: Double, val blockedBy: List<Contact>) {
    val blocked
        get() = blockedBy.isNotEmpty()
}

/**
 * Moves a chair the way a hand does. The hand holds a point of the chair; the wheels only roll along the
 * heading, so a pull ahead rolls the chair and a pull to the side swings it about its axle. It stops where
 * it would touch something.
 */
class Pusher(private val chair: Chair, private val room: Room) {

    /** [grip] is the held point in the chair's own frame, [drag] how far the hand moved over the floor. */
    fun push(from: Pose, grip: Vec2, drag: Vec2): Push = go(from, drag.length()) { pose, share ->
        val part = drag * share
        part.dot(pose.forward) to swing(pose, grip, part)
    }

    /** Rolls each drive wheel by its own distance, the way two hands on the rims do. [track] is the distance between the wheels. */
    fun wheel(from: Pose, left: Double, right: Double, track: Double): Push =
        go(from, maxOf(abs(left), abs(right))) { _, share -> (left + right) / 2 * share to (right - left) / track * share }

    /** Goes [length] metres in short steps. [step] says what one of them, a share of the whole, rolls and turns. */
    private fun go(from: Pose, length: Double, step: (Pose, Double) -> Pair<Double, Double>): Push {
        val steps = ceil(length / STEP).toInt().coerceIn(1, MAX_STEPS)
        var pose = from
        var rolled = 0.0
        var turned = 0.0
        var gap = clearance(chair, pose, room)
        val near = room.copy(obstacles = room.obstacles.filter { clearance(chair, from, it) < length + REACH })
        var stopped: List<Contact> = emptyList()
        for (i in 0 until steps) {
            val (roll, turn) = step(pose, 1.0 / steps)
            val next =
                sequenceOf(roll to turn, roll to 0.0, 0.0 to turn)
                    .filter { (r, t) -> abs(r) > 1e-6 || abs(t) > 1e-6 }
                    .map { (r, t) -> Triple(move(pose, r, t), r, t) }
                    .firstOrNull { (p, _, _) -> clearance(chair, p, near).let { it >= 0 || it > gap + 1e-6 } }
            if (next == null) {
                stopped = contacts(chair, move(pose, roll, turn), near, within = 0.0)
                break
            }
            pose = next.first
            rolled += next.second
            turned += next.third
            gap = clearance(chair, pose, near)
            if (next.second == 0.0 && abs(roll) > 1e-4 || next.third == 0.0 && abs(turn) > 1e-3) {
                stopped = contacts(chair, move(pose, roll, turn), near, within = 0.0)
            }
        }
        return Push(pose, rolled, turned, stopped)
    }

    /** Turn caused by the part of the pull that points across the lever from the axle to the hand. */
    private fun swing(pose: Pose, grip: Vec2, pull: Vec2): Double {
        val lever = grip.rotated(pose.yaw)
        val arm = lever.length()
        if (arm < MIN_ARM) return 0.0
        // Rolling takes the pull along the heading; only what is left can swing the chair.
        val side = pull - pose.forward * pull.dot(pose.forward)
        return (lever.z * side.x - lever.x * side.z) / (arm * arm)
    }

    private fun move(p: Pose, roll: Double, turn: Double): Pose {
        val ahead = Pose(0.0, 0.0, p.yaw + turn / 2).forward
        return Pose(p.x + ahead.x * roll, p.z + ahead.z * roll, wrapAngle(p.yaw + turn))
    }

    private companion object {
        const val STEP = 0.01
        const val MAX_STEPS = 60
        const val REACH = 0.2
        const val MIN_ARM = 0.12
    }
}

/** How far each wheel turns for a small move, so the model on screen rolls without slipping. */
data class WheelTravel(val left: Double, val right: Double) {
    companion object {
        /** [track] is the distance between the drive wheels. Turning left rolls the right wheel forward. */
        fun of(rolled: Double, turned: Double, track: Double) =
            WheelTravel(rolled - turned * track / 2, rolled + turned * track / 2)
    }
}

/**
 * The direction a castor points after the chair moves: it trails the motion of its own stem. Returns the
 * yaw of the castor in the chair's frame.
 */
fun castorYaw(stem: Vec2, rolled: Double, turned: Double, current: Double): Double {
    // Velocity of the stem in the chair's frame: rolling ahead (-z) plus the spin about the axle.
    val v = Vec2(turned * stem.z, -rolled - turned * stem.x)
    val distance = v.length()
    if (distance < 1e-6) return current
    val wanted = kotlin.math.atan2(-v.x, -v.z)
    val trail = 0.045
    return wrapAngle(current + wrapAngle(wanted - current) * (distance / trail).coerceAtMost(1.0))
}
