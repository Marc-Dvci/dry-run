package io.github.marcdvci.dryrun.core

import io.github.marcdvci.dryrun.core.Rooms.INCH
import kotlin.math.PI
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The standard chair against spaces published for it. The 1991 ADA guidelines draw an adult chair 26 inches
 * wide and 42 inches long, and give the smallest door, corridor and turning space it can use.
 */
class PublishedSpacesTest {
    private val chair = Chair.STANDARD

    private fun through(width: Double) = DryRun(Rooms.doorway(width), chair).run(Trip(Rooms.south, Rooms.north))

    @Test
    fun `the standard chair has the published width and length`() {
        assertEquals(26 * INCH, chair.width, 0.005)
        assertEquals(42 * INCH, chair.length, 0.005)
    }

    @Test
    fun `it passes a door with a 32 inch clear opening`() {
        assertEquals(Verdict.CLEAR, through(32 * INCH).verdict)
    }

    @Test
    fun `it passes a 28 inch opening, but without room for hands`() {
        val r = through(28 * INCH)
        assertEquals(Verdict.TIGHT, r.verdict)
        assertEquals(28 * INCH, r.squeezes.single().opening!!, 0.01)
    }

    @Test
    fun `it does not pass an opening narrower than itself`() {
        val r = through(24 * INCH)
        assertEquals(Verdict.STUCK, r.verdict)
        assertEquals(24 * INCH, r.squeezes.single().opening!!, 0.01)
    }

    @Test
    fun `it turns round inside a 60 inch space, and not inside a 45 inch one`() {
        assertTrue(turnsRoundIn(60 * INCH) > 0)
        assertTrue(turnsRoundIn(45 * INCH) < 0)
    }

    /** Gap of the widest way to go from facing one wall of a square to facing the opposite one. */
    private fun turnsRoundIn(side: Double): Double {
        val map = ClearanceMap.build(Room("square", Rooms.box(side, side), emptyList()), chair, 0.025, 120)
        val c = side / 2
        return WidestRoute(map).between(map.nearest(Pose(c, c + 0.2, 0.0)), listOf(map.nearest(Pose(c, c - 0.2, PI))))!!.gap
    }

    @Test
    fun `it turns round in a T of 36 inch corridors, 60 inches across`() {
        val w = 36 * INCH
        val a = 60 * INCH
        val side = (a - w) / 2
        val t =
            Room(
                "T",
                listOf(
                    Vec2(0.0, 0.0), Vec2(a, 0.0), Vec2(a, w), Vec2(a - side, w), Vec2(a - side, a), Vec2(side, a),
                    Vec2(side, w), Vec2(0.0, w),
                ),
                emptyList(),
            )
        val map = ClearanceMap.build(t, chair, 0.025, 120)
        // In by the stem looking ahead, out by the stem looking back.
        val arriving = map.nearest(Pose(a / 2, a - 0.40, 0.0))
        val leaving = map.nearest(Pose(a / 2, 0.65, PI))
        val gap = WidestRoute(map).between(arriving, listOf(leaving))!!.gap
        assertTrue(gap > -0.02) { "Gap $gap" }
    }

    @Test
    fun `it turns a corner between two 36 inch corridors`() {
        val w = 36 * INCH
        val r =
            DryRun(Rooms.corner(w), chair)
                .run(Trip(Rooms.place("foot", w / 2, 3.3, 0.0), Rooms.place("end", 3.2, w / 2, -PI / 2)))
        assertTrue(r.verdict != Verdict.STUCK) { "Gap ${r.gap}" }
    }

    @Test
    fun `it cannot turn a corner between two 27 inch corridors`() {
        val w = 27 * INCH
        val r =
            DryRun(Rooms.corner(w), chair)
                .run(Trip(Rooms.place("foot", w / 2, 3.3, 0.0), Rooms.place("end", 3.2, w / 2, -PI / 2)))
        assertEquals(Verdict.STUCK, r.verdict)
    }

    @Test
    fun `knees fit under a table with 27 inches of space, and not under a lower one`() {
        val under = { bottom: Double ->
            clearance(chair, Pose(0.0, 0.0, 0.0), Rooms.block("table", -0.6, -1.4, 0.6, -0.45, Kind.TABLE, bottom + 0.05, bottom))
        }
        assertTrue(under(27 * INCH) > 0)
        assertTrue(under(25 * INCH) < 0)
    }
}
