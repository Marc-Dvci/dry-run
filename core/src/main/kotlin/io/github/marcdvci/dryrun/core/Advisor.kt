package io.github.marcdvci.dryrun.core

import kotlin.math.PI

/** One thing to do before the chair arrives. */
sealed interface Change {
    val obstacle: Obstacle

    /** Slide a piece of furniture. [after] is where it ends up. */
    data class Move(override val obstacle: Obstacle, val by: Vec2, val after: Obstacle) : Change {
        val distance
            get() = by.length()
    }

    /** Take a piece out of the room. */
    data class Remove(override val obstacle: Obstacle) : Change
}

data class Advice(val change: Change, val before: List<TripResult>, val after: List<TripResult>) {
    val opened
        get() = before.zip(after).count { (b, a) -> a.verdict.ordinal < b.verdict.ordinal }
}

/**
 * Looks for the smallest change that opens the trips a chair can't make: each nearby piece of furniture is
 * slid in eight directions, a little further each time, until the widest route is wide enough.
 *
 * The search runs on a coarse grid; every answer is then checked again on the full grid.
 */
class Advisor(private val room: Room, private val chair: Chair, private val trips: List<Trip>) {

    fun advise(results: List<TripResult> = DryRun(room, chair).run(trips)): Advice? {
        val failing = results.filter { it.verdict != Verdict.CLEAR }
        if (failing.isEmpty()) return null
        val suspects =
            failing
                .flatMap { it.squeezes }
                .sortedByDescending { it.verdict }
                .flatMap { it.between }
                .filter { it.movable }
                .distinctBy { it.id }
                .take(MAX_SUSPECTS)
        // Comfortable first; a way that is merely possible is the second choice.
        for (goal in listOf(Verdict.CLEAR, Verdict.TIGHT)) {
            var best: Pair<Change.Move, Advice>? = null
            for (suspect in suspects) {
                val found = slide(suspect, results, goal, best?.first?.distance ?: Double.MAX_VALUE) ?: continue
                if (best == null || found.first.distance < best.first.distance) best = found
            }
            if (best != null) return best.second
            for (suspect in suspects) {
                val after = DryRun(room.without(suspect.id), chair).run(trips)
                if (opens(suspect, goal, results, after)) return Advice(Change.Remove(suspect), results, after)
            }
        }
        return null
    }

    private fun slide(suspect: Obstacle, before: List<TripResult>, goal: Verdict, ceiling: Double): Pair<Change.Move, Advice>? {
        val others = ClearanceMap.build(room, chair, COARSE_CELL, COARSE_HEADINGS, setOf(suspect.id))
        var distance = STEP
        while (distance <= FURTHEST && distance < ceiling) {
            for (k in 0 until DIRECTIONS) {
                val by = Vec2(0.0, -distance).rotated(k * 2 * PI / DIRECTIONS)
                val moved = suspect.moved(by)
                if (!room.accepts(moved)) continue
                if (!promising(others.plus(moved), before)) continue
                val after = DryRun(room.with(moved), chair).run(trips)
                if (opens(suspect, goal, before, after)) {
                    val change = Change.Move(suspect, by, moved)
                    return change to Advice(change, before, after)
                }
            }
            distance += STEP
        }
        return null
    }

    /** A quick look on the coarse grid: does every trip get through with about the gap it needs? */
    private fun promising(map: ClearanceMap, before: List<TripResult>): Boolean {
        val widest = WidestRoute(map)
        return before
            .filter { it.verdict != Verdict.CLEAR }
            .any { r ->
                val from = r.trip.from.poses.map(map::nearest).filter { it >= 0 }.maxByOrNull { map[it] } ?: return@any false
                val found = widest.between(from, r.trip.to.poses.map(map::nearest)) ?: return@any false
                found.gap > chair.sideMargin - COARSE_CELL
            }
    }

    /** Every trip that was held up beside [suspect] now reaches [goal], and no other trip got worse. */
    private fun opens(suspect: Obstacle, goal: Verdict, before: List<TripResult>, after: List<TripResult>): Boolean {
        val pairs = before.zip(after)
        if (pairs.any { (b, a) -> a.verdict > b.verdict }) return false
        val held = pairs.filter { (b, _) -> b.verdict > goal && b.squeezes.any { s -> suspect.id in s.between.map { it.id } } }
        return held.isNotEmpty() && held.all { (_, a) -> a.verdict <= goal }
    }

    private companion object {
        const val STEP = 0.05
        const val FURTHEST = 1.0
        const val DIRECTIONS = 8
        const val MAX_SUSPECTS = 3
        const val COARSE_CELL = 0.08
        const val COARSE_HEADINGS = 36
    }
}
