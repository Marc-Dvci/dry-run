package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The whole engine on a flat with known dimensions, from labelled triangles to a verdict. */
class SampleFlatTest {
    private val flat = SampleFlat.build()
    private val chair = Chair.STANDARD
    private val map = ClearanceMap.build(flat.room, chair)
    private val run = DryRun(flat.room, chair, map)
    private val results = run.run(Places.day(Places(flat.room, chair, map).find(), flat.room))

    private fun trip(to: String) = results.first { it.trip.to.name == to }

    @Test
    fun `the scan becomes furniture with the names a person would use`() {
        val names = flat.room.obstacles.map { it.name }
        for (n in listOf("bed", "side table", "toilet", "basin", "bath", "sofa", "coffee table", "dining table", "cabinet", "door")) {
            assertTrue(n in names) { "$n is missing from $names" }
        }
    }

    @Test
    fun `outlines are where the scan saw them, to the millimetre`() {
        val bed = flat.room["bed-1"]!!.hull
        assertEquals(1.40, bed.maxX - bed.minX, 0.001)
        assertEquals(2.00, bed.maxZ - bed.minZ, 0.001)
    }

    @Test
    fun `doors, knobs and skirting of a cabinet stay inside its outline`() {
        val shoes = flat.room["cabinet-2"]!!
        for (layer in shoes.slabs) {
            val hull = ConvexPolygon.of(layer.outline)
            assertEquals(1.00, hull.maxX - hull.minX, 0.001)
            assertEquals(0.34, hull.maxZ - hull.minZ, 0.001)
        }
    }

    @Test
    fun `pictures and door frames are drawn, and no chair is measured against them`() {
        assertEquals(listOf("LINTELS", "FRAMES", "PICTURES", "TILES"), flat.trim.map { it.label })
        assertEquals(RoomBuilder(SampleFlat.scan()).build("Sample flat")!!.room, flat.room)
    }

    @Test
    fun `every surface of the flat says what it is made of`() {
        for (p in flat.pieces.values.flatten() + flat.trim) assertEquals(p.triangles.size / 3, p.finishes!!.size, p.label)
    }

    @Test
    fun `the bathroom door is the 60 cm it was built with`() {
        val s = trip("Toilet").squeezes.minBy { it.clearance }
        assertEquals(Verdict.STUCK, s.verdict)
        assertEquals(SampleFlat.BATHROOM_DOOR, s.opening!!, 0.005)
    }

    @Test
    fun `no furniture is blamed for the bathroom door`() {
        val advice = Advisor(flat.room, chair).advise(trip("Toilet"))!!
        assertEquals(Chair.TRANSIT.id, (advice.change as Change.OtherChair).chair.id)
    }

    @Test
    fun `knees go under the dining table`() {
        val table = flat.room.obstacles.first { it.name == "dining table" }
        val legs = table.slabs.filter { it.bottom < 0.5 }.sumOf { s -> s.parts.sumOf { it.area() } }
        val top = table.slabs.filter { it.bottom > 0.5 }.sumOf { s -> s.parts.sumOf { it.area() } }
        assertTrue(legs < top / 10) { "Legs cover $legs, top $top" }
    }

    @Test
    fun `someone coming home has the door behind them`() {
        val door = flat.room.obstacles.first { it.kind == Kind.DOOR }
        val start = trip("Bed").drive!!.poses.first()
        val toDoor = (door.centre - start.position).normalized()
        assertTrue(start.forward.dot(toDoor) < -0.95) { "Starts at $start, door at ${door.centre}" }
    }

    @Test
    fun `someone going out ends in front of the door, facing it`() {
        val places = Places(flat.room, chair, map).find()
        val door = flat.room.obstacles.first { it.kind == Kind.DOOR }
        for (p in places.first { it.name == "Door" }.poses) assertTrue(p.forward.dot((door.centre - p.position).normalized()) > 0.95)
    }
}
