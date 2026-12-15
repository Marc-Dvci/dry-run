package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** What the engine makes of the shapes and labels a headset reports. */
class ScanTest {
    private var count = 0

    private fun thing(label: String, x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double): ScanPiece {
        val ring = listOf(Vec2(x0, z0), Vec2(x1, z0), Vec2(x1, z1), Vec2(x0, z1))
        val corners = ring.map { Vec3(it.x, bottom, it.z) } + ring.map { Vec3(it.x, top, it.z) }
        val quads = listOf(listOf(4, 7, 6, 5), listOf(0, 1, 2, 3)) + (0 until 4).map { listOf(it, it + 4, (it + 1) % 4 + 4, (it + 1) % 4) }
        return ScanPiece("p${count++}", label, corners, quads.flatMap { (a, b, c, d) -> listOf(a, b, c, a, c, d) }.toIntArray())
    }

    private fun floor(height: Double = 0.0, x1: Double = 6.0, z1: Double = 5.0) =
        ScanPiece("f${count++}", "FLOOR", listOf(Vec3(0.0, height, 0.0), Vec3(x1, height, 0.0), Vec3(x1, height, z1), Vec3(0.0, height, z1)), intArrayOf(0, 2, 1, 0, 3, 2))

    private fun room(vararg things: ScanPiece, planes: List<ScanPlane> = emptyList()) = RoomBuilder(listOf(floor()) + things, planes).build("test")!!

    private fun level(label: String, x0: Double, z0: Double, x1: Double, z1: Double, height: Double) =
        ScanPlane("top", label, listOf(Vec3(x0, height, z0), Vec3(x1, height, z0), Vec3(x1, height, z1), Vec3(x0, height, z1)), level = true)

    @Test
    fun `a scan without a floor is not a room`() {
        assertNull(RoomBuilder(listOf(thing("SOFA", 1.0, 1.0, 3.0, 2.0, 0.0, 0.8))).build("test"))
    }

    @Test
    fun `the floor is the largest one, and heights are measured from it`() {
        val scan = RoomBuilder(listOf(floor(height = 0.40), floor(height = 0.0, x1 = 1.0, z1 = 1.0), thing("SOFA", 2.0, 2.0, 4.0, 3.0, 0.40, 1.20))).build("test")!!
        assertEquals(0.40, scan.floorHeight, 1e-9)
        assertEquals("sofa", scan.room.obstacles.single().name)
        assertEquals(0.02, scan.room.obstacles.single().slabs.minOf { it.bottom }, 1e-9)
    }

    @Test
    fun `a vase moves with the table it stands on`() {
        val scan = room(thing("TABLE", 2.0, 2.0, 3.0, 2.6, 0.0, 0.40), thing("UNKNOWN", 2.4, 2.2, 2.6, 2.4, 0.40, 0.75))
        assertEquals(listOf("coffee table"), scan.room.obstacles.map { it.name })
        assertEquals(2, scan.pieces.getValue("table-1").size)
    }

    @Test
    fun `a throw that hangs from the sofa to the floor is part of the sofa`() {
        val scan = room(thing("SOFA", 1.0, 1.0, 3.0, 2.0, 0.0, 0.8), thing("UNKNOWN", 1.4, 1.1, 1.9, 2.0, 0.01, 0.82))
        assertEquals(listOf("sofa"), scan.room.obstacles.map { it.name })
    }

    @Test
    fun `nothing that hangs over the head or lies flat on the floor is in the way`() {
        val scan = room(thing("LAMP", 2.0, 2.0, 2.4, 2.4, 1.60, 2.0), thing("RUG", 1.0, 1.0, 4.0, 3.0, 0.0, 0.015), thing("WALL_ART", 1.0, 0.0, 2.0, 0.03, 0.9, 1.5))
        assertTrue(scan.room.obstacles.isEmpty()) { "${scan.room.obstacles.map { it.name }}" }
    }

    @ParameterizedTest(name = "{0} of {1} x {2} m, {3} m high, is a {4}, movable: {5}")
    @CsvSource(
        "TABLE, 1.6, 0.9, 0.75, dining table, true",
        "TABLE, 1.0, 0.6, 0.75, desk, true",
        "TABLE, 1.0, 0.6, 0.40, coffee table, true",
        "TABLE, 0.4, 0.4, 0.50, side table, true",
        "CHAIR, 0.9, 0.8, 0.90, armchair, true",
        "CHAIR, 0.4, 0.4, 0.45, stool, true",
        "CHAIR, 0.4, 0.4, 0.90, chair, true",
        "CABINET, 2.0, 0.6, 0.90, counter, false",
        "CABINET, 1.0, 0.4, 0.90, cabinet, true",
        "CABINET, 1.0, 0.6, 2.10, cabinet, false",
        "LAMP, 0.3, 0.3, 1.60, floor lamp, true",
        "REFRIGERATOR, 0.6, 0.6, 1.80, fridge, false",
        "WASHING_MACHINE, 0.6, 0.6, 0.85, washing machine, false",
        "STAIRWAY, 1.0, 1.0, 1.00, stairs, false",
        "OPENING, 0.9, 0.1, 2.00, door, false",
        "SOMETHING_NEW, 0.5, 0.5, 0.50, object, true",
    )
    fun `things get the names a person would use, and fitted ones stay`(label: String, width: Double, depth: Double, height: Double, name: String, movable: Boolean) {
        val it = room(thing(label, 1.0, 1.0, 1.0 + width, 1.0 + depth, 0.0, height)).room.obstacles.single()
        assertEquals(name, it.name)
        assertEquals(movable, it.movable)
    }

    @ParameterizedTest(name = "{0} m wide, standing at {1} m")
    @CsvSource("0.20, 1.0", "0.25, 1.0", "0.28, 1.0", "0.30, 1.0", "0.40, 1.0", "0.60, 1.0", "0.20, 1.011", "0.28, 1.011", "0.30, 1.011", "0.60, 1.011", "0.33, 1.0173")
    fun `a post that is only its four sides is in the way at its full width`(size: Double, at: Double) {
        val post = room(thing("COLUMN", at, at, at + size, at + size, 0.0, 2.4)).room.obstacles.single()
        assertEquals(2, post.slabs.size)
        for (layer in post.slabs) {
            val hull = ConvexPolygon.of(layer.outline)
            assertEquals(size, hull.maxX - hull.minX, 0.001)
            assertEquals(size, hull.maxZ - hull.minZ, 0.001)
        }
    }

    @ParameterizedTest(name = "a level surface labelled {0} at {1} m is a place to sit: {2}")
    @CsvSource("TABLE, 0.75, Dining table", "TABLE, 0.95, High table", "TABLE, 0.40,", "CABINET, 0.75,")
    fun `a table top inside a kitchen island is a place of its own`(label: String, height: Double, place: String?) {
        val island = thing("CABINET", 2.0, 2.0, 4.0, 3.0, 0.0, height)
        val home = room(island, planes = listOf(level(label, 2.0, 2.0, 4.0, 3.0, height))).room
        assertEquals(listOfNotNull(place), Places(home, Chair.STANDARD, ClearanceMap.build(home, Chair.STANDARD)).find().map { it.name })
    }

    @Test
    fun `a table the mesh already knows is not counted twice`() {
        val home = room(thing("TABLE", 2.0, 2.0, 3.6, 3.0, 0.0, 0.75), planes = listOf(level("TABLE", 2.0, 2.0, 3.6, 3.0, 0.75))).room
        assertTrue(home.surfaces.isEmpty())
    }

    @Test
    fun `two doors have two names, and a day goes from one to the other`() {
        val home = room(thing("DOOR", 0.0, 2.0, 0.05, 2.9, 0.0, 2.0), thing("DOOR", 5.95, 2.0, 6.0, 2.9, 0.0, 2.0)).room
        val places = Places(home, Chair.STANDARD, ClearanceMap.build(home, Chair.STANDARD)).find()
        assertEquals(listOf("Door 1", "Door 2"), places.map { it.name })
        assertEquals(listOf("Door 1 to Door 2"), Places.day(places, home).map { it.name })
    }

    @Test
    fun `a sofa is entered from its front and a bed from its long sides`() {
        val home = room(thing("SOFA", 1.0, 0.0, 3.0, 0.9, 0.0, 0.45), thing("BED", 4.0, 1.5, 5.0, 3.5, 0.0, 0.5)).room
        val places = Places(home, Chair.STANDARD, ClearanceMap.build(home, Chair.STANDARD)).find()
        for (p in places.first { it.name == "Sofa" }.poses) assertTrue(p.z > 0.9) { "$p is not in front of the sofa" }
        for (p in places.first { it.name == "Bed" }.poses) assertTrue(p.x < 4.0 || p.x > 5.0) { "$p is at the foot of the bed" }
    }
}
