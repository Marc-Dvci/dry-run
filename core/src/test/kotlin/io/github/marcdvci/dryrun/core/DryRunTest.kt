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
    fun `a doorway in a single wall is measured as an opening`() {
        val apart = Rooms.doorway(0.60)
        val wall = Obstacle("walls", Kind.WALL, apart.obstacles.flatMap { it.slabs })
        val s = DryRun(apart.copy(obstacles = listOf(wall)), chair).run(across).squeezes.single()
        assertEquals(0.60, s.opening!!, 0.01)
        assertEquals(Verdict.STUCK, s.verdict)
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

    @Test
    fun `a chair that does not pass halts just before it would touch`() {
        val room = Rooms.doorway(0.55)
        val r = DryRun(room, chair).run(across)
        val poses = r.drive!!.poses
        val halt = poses[r.stopsAt!!]
        assertTrue(clearance(chair, halt, room) >= -DryRun.OVERLAP) { "Overlaps by ${clearance(chair, halt, room)}" }
        assertTrue(clearance(chair, poses[r.stopsAt!! + 1], room) < -DryRun.OVERLAP)
        // It started on the south side and its footrests reached the wall, whose near face is at 2.05 m.
        assertTrue(halt.z > 2.05) { "Halted at $halt, past the doorway" }
        assertTrue(poses.take(r.stopsAt!!).all { clearance(chair, it, room) >= -DryRun.OVERLAP })
    }

    @Test
    fun `a chair that passes, even barely, does not halt`() {
        for (w in listOf(0.70, 0.90)) assertNull(DryRun(Rooms.doorway(w), chair).run(across).stopsAt) { "Opening of $w m" }
    }
}
