package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A wall five metres long and 2.5 m high, scanned with its floor at 0.15 m, as the emulator reports one. */
class WallFacesTest {
    private val floor = 0.15

    private fun upright(label: String, x0: Double, x1: Double, z: Double, height: Double, level: Boolean = false) =
        ScanPlane("$label $x0", label, listOf(Vec3(x0, floor, z), Vec3(x1, floor, z), Vec3(x1, floor + height, z), Vec3(x0, floor + height, z)), level)

    private val wall = upright("WALL", 0.0, 5.0, -2.0, 2.5)

    private fun List<WallFace>.spans() = map { f -> listOf(minOf(f.a.x, f.b.x), maxOf(f.a.x, f.b.x), f.bottom, f.top).map { Math.round(it * 100) / 100.0 } }.sortedBy { it[0] }

    @Test
    fun `a wall without a door is one face from floor to ceiling`() {
        assertEquals(listOf(listOf(0.0, 5.0, 0.15, 2.65)), wallFaces(listOf(wall), emptyList()).spans())
    }

    @Test
    fun `a door is left open and the wall above it stays`() {
        val faces = wallFaces(listOf(wall, upright("DOOR", 2.0, 2.9, -1.9, 2.04)), emptyList())
        assertEquals(listOf(listOf(0.0, 2.0, 0.15, 2.65), listOf(2.0, 2.9, 2.19, 2.65), listOf(2.9, 5.0, 0.15, 2.65)), faces.spans())
    }

    @Test
    fun `a door known only from the mesh is left open too`() {
        val mesh = ScanPiece("d", "DOOR", listOf(Vec3(4.1, floor, -2.05), Vec3(5.0, floor, -2.0), Vec3(5.0, floor + 2.5, -1.95)), intArrayOf(0, 1, 2))
        assertEquals(listOf(listOf(0.0, 4.1, 0.15, 2.65)), wallFaces(listOf(wall), listOf(mesh)).spans())
    }

    @Test
    fun `a door in another wall changes nothing`() {
        val across = upright("DOOR", 2.0, 2.9, 1.0, 2.04)
        assertEquals(1, wallFaces(listOf(wall, across), emptyList()).size)
    }

    @Test
    fun `the same door seen twice is cut once`() {
        val faces = wallFaces(listOf(wall, upright("DOOR", 2.0, 2.9, -1.9, 2.04), upright("OPENING", 1.95, 2.9, -2.0, 2.04)), emptyList())
        val open = faces.filter { it.bottom < 1.0 }.spans()
        assertEquals(listOf(listOf(0.0, 1.95), listOf(2.9, 5.0)), open.map { it.take(2) })
    }

    @Test
    fun `floors, ceilings and slivers are not walls`() {
        val planes = listOf(upright("WALL", 0.0, 0.01, 0.0, 2.5), upright("CEILING", 0.0, 5.0, 0.0, 2.5), upright("WALL", 0.0, 5.0, 0.0, 2.5, level = true))
        assertTrue(wallFaces(planes, emptyList()).isEmpty())
    }
}
