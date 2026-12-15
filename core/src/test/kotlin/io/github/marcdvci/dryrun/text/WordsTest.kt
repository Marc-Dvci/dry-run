package io.github.marcdvci.dryrun.text

import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.ClearanceMap
import io.github.marcdvci.dryrun.core.DryRun
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Obstacle
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Places
import io.github.marcdvci.dryrun.core.SampleFlat
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Verdict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** The sentences on the card, built from the engine's numbers without changing them. */
class WordsTest {
    private val flat = SampleFlat.build()
    private val room = flat.room
    private val chair = Chair.STANDARD

    @Test
    fun `the hall says how wide it is and how wide the chair needs it`() {
        val map = ClearanceMap.build(room, chair)
        val trips = Places.day(Places(room, chair, map).find(), room)
        val hall = DryRun(room, chair, map).run(trips.first { it.name == "Door to Bed" })
        val worst = hall.squeezes.minBy { it.clearance }
        assertEquals(Verdict.STUCK, worst.verdict)
        assertEquals("Between the cabinet and the wall", Words.between(worst))
        assertEquals("65 cm here. This chair needs 76 cm.", Words.squeeze(worst))
    }

    @Test
    fun `a slide is rounded up to the next centimetre and names where it goes`() {
        val sofa = room.obstacles.first { it.name == "sofa" }
        val by = Vec2(0.2341, 0.0)
        val table = room.obstacles.first { it.name == "dining table" }
        assertEquals("Slide the sofa 24 cm toward the dining table", Words.change(Change.Move(sofa, by, sofa.moved(by)), table))
        assertEquals("Slide the sofa 24 cm", Words.change(Change.Move(sofa, by, sofa.moved(by)), null))
    }

    @Test
    fun `taking away and changing chair are said plainly`() {
        val cabinet = room.obstacles.first { it.name == "cabinet" }
        assertEquals("Take the cabinet away", Words.change(Change.Remove(cabinet), null))
        assertEquals("The transit chair gets through", Words.change(Change.OtherChair(Chair.TRANSIT, Verdict.CLEAR), null))
    }

    @Test
    fun `a bed that is brought in is said by what it stands next to`() {
        val bed = box("hospital bed", Kind.BED, 0.0, 0.0)
        val sofa = box("sofa", Kind.SOFA, 1.5, 0.0)
        val far = box("table", Kind.TABLE, 3.5, 0.0)
        val wall = box("wall", Kind.WALL, 0.0, 1.0)
        val home = io.github.marcdvci.dryrun.core.Room("test", listOf(Vec2(-5.0, -5.0), Vec2(5.0, -5.0), Vec2(5.0, 5.0), Vec2(-5.0, 5.0)), listOf(far, sofa, wall, bed))
        val bring = Change.Bring(bed)
        assertEquals("Stand the bed by the sofa", Words.change(bring, landmark(home, bring)))
        assertEquals("Stand the bed where the model shows it", Words.change(bring, landmark(home.copy(obstacles = listOf(bed)), bring)))
        assertEquals(null, landmark(home, Change.Remove(sofa)))
    }

    @Test
    fun `a chair is described by its width and length in centimetres`() {
        assertEquals("66 cm wide, 107 cm long", Words.chair(Chair.STANDARD))
    }

    @ParameterizedTest(name = "a move of ({0}, {1}) heads {2} degrees")
    @CsvSource("0, -1, 0", "1, 0, 90", "0, 1, 180", "-1, 0, 270")
    fun `headings are measured clockwise from straight ahead`(x: Double, z: Double, degrees: Int) {
        assertEquals(degrees, Words.heading(Vec2(x, z)))
    }

    @Test
    fun `a spot without an opening says how much room is left or missing`() {
        val sofa = box("sofa", Kind.SOFA, 0.0, 0.0)
        assertEquals("No room to turn: 12 cm short.", Words.squeeze(spot(Verdict.STUCK, -0.113, listOf(sofa))))
        assertEquals("3 cm left beside the chair.", Words.squeeze(spot(Verdict.TIGHT, 0.031, listOf(sofa))))
        assertEquals("Passes.", Words.squeeze(spot(Verdict.CLEAR, 0.2, listOf(sofa))))
    }

    @Test
    fun `a spot is named after what is around it`() {
        val wall = box("w", Kind.WALL, 0.0, 0.0)
        val bed = box("bed", Kind.BED, 1.0, 0.0)
        assertEquals("Here", Words.between(spot(Verdict.TIGHT, 0.01, emptyList())))
        assertEquals("Beside the bed", Words.between(spot(Verdict.TIGHT, 0.01, listOf(bed))))
        assertEquals("In the doorway", Words.between(spot(Verdict.STUCK, -0.05, listOf(wall, wall.copy(id = "w2")), opening = 0.6)))
        assertEquals("Between the bed and the wall", Words.between(spot(Verdict.STUCK, -0.05, listOf(bed, wall))))
    }

    @Test
    fun `a slide is said toward the first thing it meets on its way`() {
        val table = box("table", Kind.TABLE, 0.0, 0.0)
        val sofa = box("sofa", Kind.SOFA, 2.0, 0.0)
        val bed = box("bed", Kind.BED, 0.0, 2.0)
        val r = io.github.marcdvci.dryrun.core.Room("test", listOf(Vec2(-5.0, -5.0), Vec2(5.0, -5.0), Vec2(5.0, 5.0), Vec2(-5.0, 5.0)), listOf(table, sofa, bed))
        val east = Vec2(0.3, 0.0)
        val south = Vec2(0.0, 0.3)
        assertEquals("sofa", neighbour(r, Change.Move(table, east, table.moved(east)))?.name)
        assertEquals("bed", neighbour(r, Change.Move(table, south, table.moved(south)))?.name)
        assertEquals(null, neighbour(r, Change.Move(table, east * -1.0, table.moved(east * -1.0))))
        assertEquals("Slide the table 30 cm toward the sofa", Words.change(Change.Move(table, east, table.moved(east)), r))
    }

    @Test
    fun `a slide with nothing ahead of it is said by what it leaves`() {
        val table = box("table", Kind.TABLE, 0.0, 0.0)
        val sofa = box("sofa", Kind.SOFA, 2.0, 0.0)
        val r = io.github.marcdvci.dryrun.core.Room("test", listOf(Vec2(-5.0, -5.0), Vec2(5.0, -5.0), Vec2(5.0, 5.0), Vec2(-5.0, 5.0)), listOf(table, sofa))
        val west = Vec2(-0.25, 0.0)
        assertEquals("Slide the table 25 cm away from the sofa", Words.change(Change.Move(table, west, table.moved(west)), r))
        assertEquals("Slide the table 25 cm", Words.change(Change.Move(table, west, table.moved(west)), r.copy(obstacles = listOf(table))))
        assertEquals("Take the sofa away", Words.change(Change.Remove(sofa), r))
    }

    private fun box(id: String, kind: Kind, x: Double, z: Double) =
        Obstacle(id, kind, listOf(Vec2(x - 0.4, z - 0.4), Vec2(x + 0.4, z - 0.4), Vec2(x + 0.4, z + 0.4), Vec2(x - 0.4, z + 0.4)), 0.0, 0.8)

    private fun spot(verdict: Verdict, clearance: Double, between: List<Obstacle>, opening: Double? = null) =
        Squeeze(Pose(0.0, 0.0, 0.0), verdict, clearance, between, opening, 0.76)
}
