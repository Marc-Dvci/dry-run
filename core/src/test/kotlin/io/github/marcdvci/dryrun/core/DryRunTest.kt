package io.github.marcdvci.dryrun.core

import kotlin.math.abs
import kotlin.math.PI
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DryRunTest {
    private val chair = Chair.STANDARD
    private val across = Trip(Rooms.south, Rooms.north)

    @Test
    fun `every opening from 50 to 110 cm gets the verdict its width deserves`() {
        for (w in 50..110) {
            val width = w / 100.0
            val expected =
                when {
                    width < chair.width -> Verdict.STUCK
                    width < chair.width + 2 * chair.sideMargin -> Verdict.TIGHT
                    else -> Verdict.CLEAR
                }
            val r = DryRun(Rooms.doorway(width), chair).run(across)
            assertEquals(expected, r.verdict) { "Opening of $w cm, gap ${r.gap}, ${r.squeezes}" }
        }
    }

    @Test
    fun `a measured opening is right to the centimetre`() {
        for (w in listOf(0.52, 0.583, 0.611, 0.67, 0.704, 0.748)) {
            val s = DryRun(Rooms.doorway(w), chair).run(across).squeezes.minBy { it.clearance }
            assertEquals(w, s.opening!!, 0.01)
            assertEquals(setOf("left wall", "right wall"), s.between.map { it.id }.toSet())
        }
    }

    @Test
    fun `the missing width is what makes the pass comfortable`() {
        val s = DryRun(Rooms.doorway(0.60), chair).run(across).squeezes.minBy { it.clearance }
        assertEquals(0.16, s.missing, 0.01)
    }

    @Test
    fun `an empty room has no squeeze and full marks`() {
        val r = DryRun(Room("empty", Rooms.box(4.0, 4.0), emptyList()), chair)
        val result = r.run(Trip(Rooms.place("a", 1.0, 3.0), Rooms.place("b", 3.0, 1.2, PI / 2)))
        assertEquals(Verdict.CLEAR, result.verdict)
        assertTrue(result.squeezes.isEmpty())
        assertNotNull(result.drive)
    }

    @Test
    fun `a drive never passes through anything`() {
        val room = Rooms.doorway(0.80)
        val drive = DryRun(room, chair).run(across).drive!!
        val worst = drive.poses.minOf { clearance(chair, it, room) }
        assertTrue(worst > -0.015) { "Deepest overlap $worst m" }
    }

    @Test
    fun `a drive only makes moves a wheelchair makes`() {
        val drive = DryRun(Rooms.doorway(0.80), chair).run(Trip(Rooms.place("a", 0.8, 3.3, PI / 2), Rooms.north)).drive!!
        drive.poses.zipWithNext { a, b ->
            val d = b.position - a.position
            val sideways = d.dot(Pose(0.0, 0.0, a.yaw + wrapAngle(b.yaw - a.yaw) / 2).right)
            assertTrue(abs(sideways) < 0.002) { "Slid $sideways m sideways" }
        }
    }

    @Test
    fun `a place walled off on all sides is out of reach`() {
        val room =
            Room("sealed", Rooms.box(5.0, 4.0), listOf(Rooms.block("wall", 0.0, 1.95, 5.0, 2.05, Kind.WALL, 2.4)))
        assertEquals(Verdict.STUCK, DryRun(room, chair).run(across).verdict)
    }

    @Test
    fun `something flat enough to roll over is not in the way`() {
        val rug = Rooms.block("rug", 1.0, 1.0, 4.0, 3.0, Kind.RUG, 0.015)
        val room = Room("rug", Rooms.box(5.0, 4.0), listOf(rug))
        assertEquals(Verdict.CLEAR, DryRun(room, chair).run(across).verdict)
    }

    @Test
    fun `a narrower chair gets where a wider one cannot`() {
        val room = Rooms.doorway(0.62)
        assertEquals(Verdict.STUCK, DryRun(room, Chair.STANDARD).run(across).verdict)
        assertEquals(Verdict.TIGHT, DryRun(room, Chair.TRANSIT).run(across).verdict)
    }

    @Test
    fun `reach covers the near side only when the door is too narrow`() {
        val shut = DryRun(Rooms.doorway(0.55), chair).reach(Rooms.south.poses[0]).share
        val open = DryRun(Rooms.doorway(0.95), chair).reach(Rooms.south.poses[0]).share
        assertTrue(shut < 0.35) { "Reached $shut" }
        assertTrue(open > 2 * shut * 0.95) { "Reached $open against $shut" }
    }

    @Test
    fun `the interpolated gap stays close to the exact one`() {
        val room = Rooms.doorway(0.80)
        val map = ClearanceMap.build(room, chair)
        val r = kotlin.random.Random(3)
        repeat(400) {
            val p = Pose(r.nextDouble(1.0, 4.0), r.nextDouble(1.0, 3.2), r.nextDouble(-PI, PI))
            val exact = clearance(chair, p, room).coerceIn(-0.2, ClearanceMap.CAP)
            if (exact > -0.2) assertEquals(exact, map.sample(p).coerceIn(-0.2, ClearanceMap.CAP), 0.04)
        }
    }

    @Test
    fun `the map agrees exactly with the geometry at its grid points`() {
        val room = Rooms.doorway(0.80)
        val map = ClearanceMap.build(room, chair)
        val r = kotlin.random.Random(5)
        repeat(500) {
            val i = r.nextInt(map.size)
            val p = map.pose(i)
            if (!pointInOutline(p.position, room.floor)) return@repeat
            assertEquals(clearance(chair, p, room).coerceAtMost(ClearanceMap.CAP), map[i].toDouble(), 1e-4)
        }
    }
}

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

    @Test
    fun `it proposes the smallest slide that opens the way`() {
        val advice = Advisor(room(0.55), chair, listOf(across)).advise()!!
        val move = advice.change as Change.Move
        assertEquals("cabinet", move.obstacle.id)
        // 55 cm must become 76: the cabinet needs to slide 21 cm, and the search goes by fives.
        assertEquals(0.25, move.distance, 0.051)
        assertTrue(move.by.x > 0.14)
        assertEquals(Verdict.CLEAR, advice.after.single().verdict)
    }

    @Test
    fun `the advice holds when the dry run is repeated in the changed room`() {
        val before = room(0.60)
        val move = Advisor(before, chair, listOf(across)).advise()!!.change as Change.Move
        assertEquals(Verdict.CLEAR, DryRun(before.with(move.after), chair).run(across).verdict)
        assertTrue(before.accepts(move.after))
    }

    @Test
    fun `it has nothing to say about a room that works`() {
        assertNull(Advisor(room(1.0), chair, listOf(across)).advise())
    }

    @Test
    fun `it never proposes to move a wall`() {
        assertNull(Advisor(room(0.5, movable = false), chair, listOf(across)).advise())
    }
}
