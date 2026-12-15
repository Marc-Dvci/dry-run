package io.github.marcdvci.dryrun.core

import java.util.stream.Collectors
import kotlin.math.PI

/** One thing to do before the chair arrives. */
sealed interface Change {
    /** Slide a piece of furniture. [after] is where it ends up. */
    data class Move(val obstacle: Obstacle, val by: Vec2, val after: Obstacle) : Change {
        val distance
            get() = by.length()
    }

    /** Stand something in the room that the scan did not find there. */
    data class Bring(val obstacle: Obstacle) : Change

    /** Take a piece out of the room. */
    data class Remove(val obstacle: Obstacle) : Change

    /** No furniture is to blame: another chair passes where this one can't. */
    data class OtherChair(val chair: Chair, val verdict: Verdict) : Change
}

/** [trip] is the trip the change is for; [after] is how that trip goes once it is made. */
data class Advice(val change: Change, val trip: Trip, val after: TripResult)

/**
 * Looks for the smallest change that opens a trip: each piece of furniture at the tight spot is slid in eight
 * directions, a little further each time. If no slide helps it tries the room without the piece, and then
 * the other chairs.
 *
 * Every position is tried on a coarse grid; the promising ones are run again in full, nearest first, and
 * only a change that passes the full run and leaves no other trip worse is proposed. What is in [stays] is never
 * touched: the person said so.
 */
class Advisor(private val room: Room, private val chair: Chair, private val others: List<TripResult> = emptyList(), private val stays: Set<String> = emptySet()) {

    fun advise(result: TripResult): Advice? {
        if (result.verdict == Verdict.CLEAR) return null
        val trip = result.trip
        val suspects = result.squeezes.sortedBy { it.clearance }.flatMap { it.between }.filter { it.movable && it.id !in stays }.distinctBy { it.id }.take(MAX_SUSPECTS)
        val slides = suspects.flatMap { slides(it, trip) }.sortedBy { it.distance }
        // Comfortable first; a way that is merely possible is the second choice.
        val tried = ArrayList<Pair<Change.Move, TripResult>>()
        // The room without the piece is mapped once; each position only adds the piece back.
        val cleared = HashMap<String, ClearanceMap>()
        for (s in slides.take(MOST_FULL_RUNS)) {
            val rest = cleared.getOrPut(s.obstacle.id) { ClearanceMap.build(room, chair, skip = setOf(s.obstacle.id)) }
            val after = DryRun(room.with(s.after), chair, rest.plus(s.after)).run(trip)
            if (after.verdict == Verdict.CLEAR && harmless(room.with(s.after))) return Advice(s, trip, after)
            tried.add(s to after)
        }
        // The bed is why the trips are driven: it can be slid, never taken away.
        for (s in suspects.filter { it.id != CareBed.ID }) {
            val without = room.without(s.id)
            val after = DryRun(without, chair).run(trip)
            if (after.verdict == Verdict.CLEAR) return Advice(Change.Remove(s), trip, after)
        }
        tried.firstOrNull { (s, after) -> after.verdict < result.verdict && harmless(room.with(s.after)) }?.let { (s, after) ->
            return Advice(s, trip, after)
        }
        return Chair.ALL.filter { it.id != chair.id }
            .map { it to DryRun(room, it).run(trip) }
            .filter { it.second.verdict < result.verdict }
            .minWithOrNull(compareBy({ it.second.verdict }, { -it.second.gap }))
            ?.let { (c, after) -> Advice(Change.OtherChair(c, after.verdict), trip, after) }
    }

    /** No trip that works today stops working. */
    private fun harmless(changed: Room): Boolean {
        if (others.isEmpty()) return true
        val run = DryRun(changed, chair)
        return others.all { run.run(it.trip).verdict <= it.verdict }
    }

    /** The slides of one piece after which, on the coarse grid, the trip seems to have the room it needs. */
    private fun slides(suspect: Obstacle, trip: Trip): List<Change.Move> {
        val rest = ClearanceMap.build(room, chair, COARSE_CELL, COARSE_HEADINGS, setOf(suspect.id))
        val candidates =
            (1..STEPS).flatMap { i ->
                (0 until DIRECTIONS).mapNotNull { k ->
                    val by = Vec2(0.0, -i * STEP).rotated(k * 2 * PI / DIRECTIONS)
                    val after = suspect.moved(by)
                    if (room.accepts(after)) Change.Move(suspect, by, after) else null
                }
            }
        return candidates
            .parallelStream()
            .filter { seemsOpen(rest.plus(it.after), trip) }
            .collect(Collectors.toList())
    }

    private fun seemsOpen(map: ClearanceMap, trip: Trip): Boolean {
        val from = trip.from.starts.map(map::nearest).filter { it >= 0 }.maxByOrNull { map[it] } ?: return false
        val found = WidestRoute(map).between(from, trip.to.poses.map(map::nearest)) ?: return false
        return found.gap > chair.sideMargin - COARSE_SLACK
    }

    private companion object {
        const val STEP = 0.05
        const val STEPS = 18
        const val DIRECTIONS = 8
        const val MAX_SUSPECTS = 2
        const val MOST_FULL_RUNS = 8
        const val COARSE_CELL = 0.08
        const val COARSE_HEADINGS = 36

        /** The coarse grid reports a gap this much too small at worst. */
        const val COARSE_SLACK = 0.05
    }
}
