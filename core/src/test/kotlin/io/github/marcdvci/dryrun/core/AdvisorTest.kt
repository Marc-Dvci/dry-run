package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AdvisorTest {
    private val chair = Chair.STANDARD
    private val across = Trip(Rooms.south, Rooms.north)

    /** A fixed wall on the left and a cabinet on the right leave [gap] between them, and 45 cm behind. */
    private fun room(gap: Double, movable: Boolean = true) =
        Room(
            "advice",
            Rooms.box(5.0, 4.0),
            listOf(
                Rooms.block("wall", 0.0, 1.8, 2.2, 2.2, Kind.WALL, 2.4),
                Rooms.block("cabinet", 2.2 + gap, 1.8, 4.55, 2.2).copy(movable = movable),
            ),
        )

    private fun advise(room: Room) = Advisor(room, chair).advise(DryRun(room, chair).run(across))

    @Test
    fun `it proposes the smallest slide that opens the way`() {
        val move = advise(room(0.55))!!.change as Change.Move
        assertEquals("cabinet", move.obstacle.id)
        // 55 cm must become 76: the cabinet needs to slide 21 cm, and the search goes by fives.
        assertEquals(0.25, move.distance, 0.051)
        assertTrue(move.by.x > 0.14)
    }

    @Test
    fun `the advice holds when the dry run is repeated in the changed room`() {
        val before = room(0.60)
        val move = advise(before)!!.change as Change.Move
        assertEquals(Verdict.CLEAR, DryRun(before.with(move.after), chair).run(across).verdict)
        assertTrue(before.accepts(move.after))
    }

    @Test
    fun `it has nothing to say about a trip that works`() {
        assertNull(advise(room(1.0)))
    }

    @Test
    fun `when only a wall is in the way it names the chair that passes`() {
        val doorway = Rooms.doorway(0.60)
        val change = advise(doorway)!!.change as Change.OtherChair
        assertEquals(Chair.TRANSIT.id, change.chair.id)
        assertEquals(Verdict.TIGHT, change.verdict)
    }

    @Test
    fun `it stays silent when no chair passes`() {
        assertNull(advise(Rooms.doorway(0.50)))
    }
}
