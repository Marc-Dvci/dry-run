package io.github.marcdvci.dryrun.text

import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Obstacle
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.cm
import io.github.marcdvci.dryrun.core.cmUp
import io.github.marcdvci.dryrun.core.gap
import kotlin.math.atan2
import kotlin.math.roundToInt

/** Every sentence the app says about a measurement. The numbers come from the engine, unchanged. */
object Words {
    fun squeeze(s: Squeeze): String {
        val opening = s.opening
        if (opening != null) return "${cm(opening)} cm here. This chair needs ${cmUp(s.needed)} cm."
        return when (s.verdict) {
            Verdict.STUCK -> "No room to turn: ${cmUp(-s.clearance)} cm short."
            Verdict.TIGHT -> "${cm(s.clearance)} cm left beside the chair."
            Verdict.CLEAR -> "Passes."
        }
    }

    fun between(s: Squeeze): String =
        when {
            s.between.isEmpty() -> "Here"
            s.opening != null && s.between.all { it.kind == Kind.WALL } -> "In the doorway"
            s.between.size == 1 -> "Beside the ${s.between[0].name}"
            else -> "Between the ${s.between[0].name} and the ${s.between[1].name}"
        }

    /** [toward] names the nearest thing in the direction of the slide, so no one needs a compass. */
    fun change(c: Change, toward: Obstacle?): String =
        when (c) {
            is Change.Move -> "Slide the ${c.obstacle.name} ${cmUp(c.distance)} cm" + (toward?.let { " toward the ${it.name}" } ?: "")
            is Change.Bring -> "Stand the ${c.obstacle.name} " + (toward?.let { "by the ${it.name}" } ?: "where the model shows it")
            is Change.Remove -> "Take the ${c.obstacle.name} away"
            is Change.OtherChair -> "The ${c.chair.name.lowercase()} chair gets through"
        }

    /** The same, told by what stands in [room]: what a slide goes toward or, with nothing ahead, what it goes away from. */
    fun change(c: Change, room: io.github.marcdvci.dryrun.core.Room): String {
        val by = landmark(room, c)
        val behind = if (by == null && c is Change.Move) neighbour(room, c.copy(by = c.by * -1.0)) else null
        return change(c, by) + (behind?.let { " away from the ${it.name}" } ?: "")
    }

    fun chair(c: Chair) = "${cm(c.width)} cm wide, ${cm(c.length)} cm long"

    fun heading(by: Vec2): Int = Math.floorMod(Math.toDegrees(atan2(by.x, -by.z)).roundToInt(), 360)
}

/** What to name beside [change], so a list can be followed without a plan: what a slide goes toward, or what a new piece stands by. */
fun landmark(room: io.github.marcdvci.dryrun.core.Room, change: Change): Obstacle? =
    when (change) {
        is Change.Move -> neighbour(room, change)
        is Change.Bring ->
            room.obstacles
                .filter { it.id != change.obstacle.id && it.name != "object" && it.kind != Kind.WALL && it.hull.area() > 0.05 }
                .minByOrNull { gap(it.hull, change.obstacle.hull) }
        else -> null
    }

/** The thing one meets first when going the way of a slide. */
fun neighbour(room: io.github.marcdvci.dryrun.core.Room, move: Change.Move): Obstacle? {
    val way = move.by.normalized()
    val from = move.obstacle.centre
    return room.obstacles
        .filter { it.id != move.obstacle.id && it.name != "object" && it.hull.area() > 0.05 }
        .mapNotNull { o ->
            val nearest = o.hull.points.minBy { it.distanceTo(from) }
            val d = nearest - from
            if (d.length() < 0.05 || d.normalized().dot(way) < 0.8) null else o to d.length()
        }
        .minByOrNull { it.second }
        ?.first
}
