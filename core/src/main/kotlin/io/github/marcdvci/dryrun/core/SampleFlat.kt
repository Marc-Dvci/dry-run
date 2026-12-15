package io.github.marcdvci.dryrun.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A small flat to rehearse in when there is no scan: a bedroom, a bathroom behind a 63 cm door, a hall with a
 * shoe cabinet, and a living room. It is built as a labelled scan and goes through the same [RoomBuilder].
 */
object SampleFlat {
    private const val WALL = 0.10
    private const val CEILING = 2.5
    private const val LINTEL = 2.04

    /** The hall side and the room side of the wall with the three doorways. */
    private const val HALL = 3.8
    private const val ROOMS = 3.7

    /** Clear width of a 63 cm door once it stands open. */
    const val BATHROOM_DOOR = 0.60
    const val WIDTH = 8.4
    const val DEPTH = 4.9

    private class Doorway(val from: Double, val to: Double, val at: Double, val clear: Double)

    /** To the bedroom, the bathroom and the living room. */
    private val DOORWAYS = listOf(Doorway(0.0, 3.4, 2.33, 0.90), Doorway(3.5, 5.4, 4.05, BATHROOM_DOOR), Doorway(5.5, WIDTH, 5.75, 0.93))

    fun scan(): List<ScanPiece> =
        Builder()
            .apply {
                floor()
                walls()
                bedroom()
                bathroom()
                hall()
                living()
            }
            .pieces

    fun build(): ScannedRoom = RoomBuilder(scan()).build("Sample flat")!!.copy(trim = trim())

    /** What hangs on the walls or lies on the floor: seen from the seat, and never in the way. */
    fun trim(): List<ScanPiece> =
        Builder()
            .apply {
                doorFrames()
                pictures()
                piece("TILES") { paint(Finish.TILE) { slab(3.5, WALL, 5.4, ROOMS, 0.0015, 0.0015) } }
            }
            .pieces

    private fun Builder.floor() = piece("FLOOR") { slab(0.0, 0.0, WIDTH, DEPTH, 0.0, 0.0) }

    private fun Builder.walls() =
        piece("WALL") {
            wall(0.0, 0.0, WIDTH, WALL)
            wall(0.0, DEPTH - WALL, WIDTH, DEPTH)
            wall(0.0, 0.0, WALL, DEPTH)
            wall(WIDTH - WALL, 0.0, WIDTH, DEPTH)
            // Bedroom | bathroom | living room.
            wall(3.4, 0.0, 3.5, ROOMS)
            wall(5.4, 0.0, 5.5, ROOMS)
            for (d in DOORWAYS) {
                wall(d.from, ROOMS, d.at, HALL)
                wall(d.at + d.clear, ROOMS, d.to, HALL)
                box(d.at, ROOMS, d.at + d.clear, HALL, LINTEL, CEILING)
            }
        }

    private fun Builder.bedroom() {
        piece("BED") {
            paint(Finish.WOOD) {
                box(0.75, 0.14, 2.15, 0.20, 0.0, 1.05)
                box(0.75, 0.20, 2.15, 2.14, 0.12, 0.30)
            }
            paint(Finish.DARK) { feet(0.77, 0.24, 2.13, 2.12, 0.06, 0.12) }
            paint(Finish.LINEN) {
                soft(0.765, 0.20, 2.135, 2.125, 0.30, 0.46, 0.02)
                soft(0.84, 0.25, 1.41, 0.63, 0.45, 0.60, 0.07)
                soft(1.49, 0.25, 2.06, 0.63, 0.45, 0.60, 0.07)
                soft(0.755, 0.72, 2.145, 0.95, 0.38, 0.51, 0.02)
            }
            paint(Finish.CLOTH) { soft(0.75, 0.94, 2.15, 2.14, 0.24, 0.50, 0.03) }
        }
        piece("TABLE") { table(0.20, 0.18, 0.62, 0.58, 0.50) }
        piece("CABINET") { cabinet(0.12, 2.55, 1.35, 3.12, 2.05, doors = 2) }
        piece("CHAIR") { chair(2.95, 0.55, facing = -1.0) }
    }

    private fun Builder.bathroom() {
        piece("TOILET") {
            paint(Finish.CERAMIC) {
                box(3.56, 0.12, 3.94, 0.30, 0.36, 0.78)
                box(3.55, 0.12, 3.95, 0.31, 0.78, 0.80)
                // The foot, the bowl that widens above it, and the lid.
                round(3.75, 0.50, 0.11, 0.20, 0.0, 0.14, 0.20, 0.24)
                round(3.75, 0.50, 0.17, 0.24, 0.20, 0.17, 0.24, 0.38)
                round(3.75, 0.50, 0.17, 0.24, 0.385, 0.16, 0.23, 0.42)
            }
            paint(Finish.METAL) { box(3.71, 0.19, 3.79, 0.23, 0.80, 0.81) }
        }
        piece("BASIN") {
            paint(Finish.CERAMIC) {
                // A rim round a sunken bowl.
                box(4.42, 0.12, 5.02, 0.24, 0.72, 0.86)
                box(4.42, 0.50, 5.02, 0.56, 0.72, 0.86)
                box(4.42, 0.24, 4.49, 0.50, 0.72, 0.86)
                box(4.95, 0.24, 5.02, 0.50, 0.72, 0.86)
                box(4.49, 0.24, 4.95, 0.50, 0.72, 0.75)
                round(4.72, 0.24, 0.07, 0.07, 0.0, 0.09, 0.09, 0.72)
            }
            paint(Finish.METAL) {
                box(4.705, 0.15, 4.735, 0.18, 0.86, 0.99)
                box(4.705, 0.15, 4.735, 0.30, 0.97, 0.99)
            }
        }
        piece("BATH") {
            paint(Finish.CERAMIC) {
                box(4.62, 1.45, 4.69, 2.95, 0.0, 0.56)
                box(5.31, 1.45, 5.38, 2.95, 0.0, 0.56)
                box(4.69, 1.45, 5.31, 1.52, 0.0, 0.56)
                box(4.69, 2.88, 5.31, 2.95, 0.0, 0.56)
                box(4.69, 1.52, 5.31, 2.88, 0.0, 0.14)
            }
        }
    }

    private fun Builder.hall() {
        piece("CABINET") { cabinet(5.05, 4.45, 6.05, 4.79, 0.92, doors = 2) }
        piece("DOOR") {
            paint(Finish.DOOR) {
                box(8.27, 3.86, 8.31, 4.76, 0.0, LINTEL)
                box(8.26, 3.98, 8.27, 4.64, 0.22, 0.92)
                box(8.26, 3.98, 8.27, 4.64, 1.08, 1.86)
            }
            paint(Finish.METAL) { box(8.262, 3.90, 8.27, 3.95, 0.96, 1.06) }
        }
        piece("PLANT") {
            paint(Finish.CLAY) { round(0.31, 4.61, 0.11, 0.11, 0.0, 0.15, 0.15, 0.34) }
            paint(Finish.DARK) { round(0.31, 4.61, 0.13, 0.13, 0.33, 0.13, 0.13, 0.345) }
            paint(Finish.LEAF) { for (i in 0 until 13) blade(0.31, 4.61, turn = i * 2.4, from = 0.02 + 0.006 * i, lean = 0.035 + 0.004 * i, height = 0.62 + 0.047 * (i * 5 % 13)) }
        }
    }

    private fun Builder.living() {
        piece("SOFA") {
            paint(Finish.DARK) { feet(5.76, 0.18, 7.64, 0.94, 0.05, 0.10) }
            paint(Finish.CLOTH) {
                box(5.70, 0.14, 7.70, 0.98, 0.10, 0.26)
                box(5.84, 0.14, 7.56, 0.34, 0.26, 0.74)
                for ((from, to) in listOf(5.86 to 6.695, 6.705 to 7.54)) {
                    soft(from, 0.36, to, 0.975, 0.26, 0.45, 0.025)
                    soft(from, 0.30, to, 0.48, 0.44, 0.84, 0.04)
                }
                soft(5.70, 0.14, 5.86, 0.98, 0.20, 0.62, 0.03)
                soft(7.54, 0.14, 7.70, 0.98, 0.20, 0.62, 0.03)
            }
            paint(Finish.ACCENT) { soft(5.92, 0.46, 6.32, 0.62, 0.45, 0.78, 0.05) }
        }
        piece("TABLE") { table(6.15, 1.28, 7.15, 1.82, 0.40) }
        piece("TABLE") { table(7.40, 2.45, 8.26, 3.30, 0.75) }
        piece("CHAIR") { chair(7.85, 2.52, facing = 1.0) }
        piece("WINDOW") {
            paint(Finish.GLASS) { box(8.295, 1.05, 8.32, 2.15, 0.95, 2.15) }
            paint(Finish.PAINT) {
                box(8.28, 1.0, 8.32, 1.05, 0.9, 2.2)
                box(8.28, 2.15, 8.32, 2.2, 0.9, 2.2)
                box(8.28, 1.05, 8.32, 2.15, 0.9, 0.95)
                box(8.28, 1.05, 8.32, 2.15, 2.15, 2.2)
                box(8.285, 1.58, 8.32, 1.62, 0.95, 2.15)
            }
        }
    }

    /** A board round each doorway, on both faces of its wall, and the wall above it. */
    private fun Builder.doorFrames() {
        piece("LINTELS") { paint(Finish.WALL) { for (d in DOORWAYS) box(d.at, ROOMS, d.at + d.clear, HALL, LINTEL, CEILING) } }
        piece("FRAMES") {
            paint(Finish.PAINT) {
                for (d in DOORWAYS) for ((z0, z1) in listOf(ROOMS - 0.015 to ROOMS, HALL to HALL + 0.015)) {
                    box(d.at - BOARD, z0, d.at, z1, 0.0, LINTEL + BOARD)
                    box(d.at + d.clear, z0, d.at + d.clear + BOARD, z1, 0.0, LINTEL + BOARD)
                    box(d.at, z0, d.at + d.clear, z1, LINTEL, LINTEL + BOARD)
                }
                box(8.27, 3.80, 8.30, 3.86, 0.0, LINTEL + BOARD)
                box(8.27, 4.76, 8.30, 4.80, 0.0, LINTEL + BOARD)
                box(8.27, 3.80, 8.30, 4.80, LINTEL, LINTEL + BOARD)
            }
        }
    }

    private fun Builder.pictures() =
        piece("PICTURES") {
            val hall = DEPTH - WALL
            picture(2.30, hall - 0.02, 2.80, hall, 1.30, 1.95)
            picture(3.05, hall - 0.02, 3.75, hall, 1.40, 1.85)
            picture(6.25, WALL, 7.15, WALL + 0.02, 1.25, 1.85)
            picture(1.15, WALL, 1.75, WALL + 0.02, 1.35, 1.80)
        }

    private const val BOARD = 0.06

    /** Collects shapes into labelled pieces. Heights are metres over the floor. */
    private class Builder {
        val pieces = ArrayList<ScanPiece>()
        private val vertices = ArrayList<Vec3>()
        private val triangles = ArrayList<Int>()
        private val finishes = ArrayList<Finish>()
        private var finish = Finish.WALL

        fun piece(label: String, draw: Builder.() -> Unit) {
            vertices.clear()
            triangles.clear()
            finishes.clear()
            draw()
            pieces.add(ScanPiece("sample-${pieces.size}", label, vertices.toList(), triangles.toIntArray(), finishes.toList()))
        }

        fun paint(with: Finish, draw: Builder.() -> Unit) {
            val before = finish
            finish = with
            draw()
            finish = before
        }

        private fun triangle(a: Int, b: Int, c: Int) {
            triangles += listOf(a, b, c)
            finishes += finish
        }

        private fun quad(a: Int, b: Int, c: Int, d: Int) {
            triangle(a, b, c)
            triangle(a, c, d)
        }

        fun slab(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double) {
            val ring = listOf(Vec2(x0, z0), Vec2(x1, z0), Vec2(x1, z1), Vec2(x0, z1))
            if (bottom < top) return prism(ring, bottom, ring, top)
            val at = vertices.size
            vertices += ring.map { Vec3(it.x, top, it.z) }
            quad(at, at + 3, at + 2, at + 1)
        }

        /** A solid between two rings of as many corners, one above the other. */
        private fun prism(low: List<Vec2>, bottom: Double, high: List<Vec2>, top: Double) {
            val at = vertices.size
            val n = low.size
            vertices += low.map { Vec3(it.x, bottom, it.z) }
            vertices += high.map { Vec3(it.x, top, it.z) }
            for (i in 1 until n - 1) {
                triangle(at + n, at + n + i + 1, at + n + i)
                triangle(at, at + i, at + i + 1)
            }
            for (i in 0 until n) quad(at + i, at + n + i, at + n + (i + 1) % n, at + (i + 1) % n)
        }

        fun box(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double) = slab(x0, z0, x1, z1, bottom, top)

        /** A box whose upper edges are drawn in by [bevel], as on anything stuffed. */
        fun soft(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double, bevel: Double) {
            fun ring(d: Double) = listOf(Vec2(x0 + d, z0 + d), Vec2(x1 - d, z0 + d), Vec2(x1 - d, z1 - d), Vec2(x0 + d, z1 - d))
            prism(ring(0.0), bottom, ring(0.0), top - bevel)
            prism(ring(0.0), top - bevel, ring(bevel * 0.35), top - bevel * 0.4)
            prism(ring(bevel * 0.35), top - bevel * 0.4, ring(bevel), top)
        }

        /** An oval that goes from one size at [bottom] to another at [top]. */
        fun round(x: Double, z: Double, rx0: Double, rz0: Double, bottom: Double, rx1: Double, rz1: Double, top: Double) {
            fun ring(rx: Double, rz: Double) = List(SIDES) { i -> (2 * PI * i / SIDES).let { Vec2(x + rx * cos(it), z + rz * sin(it)) } }
            prism(ring(rx0, rz0), bottom, ring(rx1, rz1), top)
        }

        /** An upright leaf that leans outwards and ends in a point. */
        fun blade(x: Double, z: Double, turn: Double, from: Double, lean: Double, height: Double) {
            val out = Vec2(cos(turn), sin(turn))
            val side = Vec2(-out.z, out.x)
            val at = vertices.size
            val steps = 4
            for (i in 0..steps) {
                val t = i.toDouble() / steps
                val centre = Vec2(x, z) + out * (from + lean * t * t)
                val half = 0.024 * (1 - t * t * t)
                for (s in listOf(-1.0, 1.0)) (centre + side * (half * s)).let { vertices += Vec3(it.x, 0.34 + height * t, it.z) }
            }
            for (i in 0 until steps) quad(at + 2 * i, at + 2 * i + 2, at + 2 * i + 3, at + 2 * i + 1)
        }

        fun wall(x0: Double, z0: Double, x1: Double, z1: Double) = box(x0, z0, x1, z1, 0.0, CEILING)

        /** A foot under each corner. */
        fun feet(x0: Double, z0: Double, x1: Double, z1: Double, size: Double, height: Double) {
            for (x in listOf(x0, x1 - size)) for (z in listOf(z0, z1 - size)) box(x, z, x + size, z + size, 0.0, height)
        }

        /** A cabinet with its doors on the side of [z0]: sides and top as deep as it gets, doors a little behind. */
        fun cabinet(x0: Double, z0: Double, x1: Double, z1: Double, height: Double, doors: Int) {
            val board = 0.018
            paint(Finish.WOOD) {
                box(x0, z0, x0 + board, z1, 0.0, height - board)
                box(x1 - board, z0, x1, z1, 0.0, height - board)
                box(x0, z0, x1, z1, height - board, height)
                box(x0 + board, z1 - 0.01, x1 - board, z1, 0.0, height - board)
                val wide = (x1 - x0 - 2 * board) / doors
                for (i in 0 until doors) box(x0 + board + wide * i + 0.002, z0 + 0.006, x0 + board + wide * (i + 1) - 0.002, z0 + 0.024, 0.09, height - board - 0.004)
            }
            paint(Finish.DARK) {
                box(x0 + board, z0 + 0.026, x1 - board, z1 - 0.01, 0.09, height - board)
                box(x0 + board, z0 + 0.05, x1 - board, z0 + 0.06, 0.0, 0.09)
            }
            val middle = (x0 + x1) / 2
            paint(Finish.METAL) { for (x in listOf(middle - 0.05, middle + 0.035)) box(x, z0, x + 0.015, z0 + 0.006, height * 0.5, height * 0.5 + 0.14) }
        }

        fun table(x0: Double, z0: Double, x1: Double, z1: Double, height: Double) = paint(Finish.WOOD) {
            box(x0, z0, x1, z1, height - 0.035, height)
            for (x in listOf(x0 + 0.03, x1 - 0.08)) for (z in listOf(z0 + 0.03, z1 - 0.08)) {
                box(x, z, x + 0.05, z + 0.05, 0.0, height - 0.035)
            }
        }

        fun chair(x: Double, z: Double, facing: Double) {
            paint(Finish.WOOD) {
                for (dx in listOf(-0.20, 0.16)) for (dz in listOf(-0.20, 0.16)) box(x + dx, z + dz, x + dx + 0.04, z + dz + 0.04, 0.0, 0.43)
                val back = if (facing > 0) z - 0.21 else z + 0.18
                for (dx in listOf(-0.21, 0.175)) box(x + dx, back, x + dx + 0.035, back + 0.03, 0.43, 0.88)
                box(x - 0.21, back, x + 0.21, back + 0.03, 0.60, 0.68)
                box(x - 0.21, back, x + 0.21, back + 0.03, 0.78, 0.88)
            }
            paint(Finish.CLOTH) { soft(x - 0.21, z - 0.21, x + 0.21, z + 0.21, 0.43, 0.48, 0.012) }
        }

        /** A framed print, hung flat on a wall that runs along x. */
        fun picture(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double) {
            val rim = 0.025
            paint(Finish.DARK) { box(x0, z0, x1, z1, bottom, top) }
            // Both faces, so the same picture hangs on either wall.
            paint(Finish.LINEN) { box(x0 + rim, z0 - 0.001, x1 - rim, z1 + 0.001, bottom + rim, top - rim) }
            val (w, h) = x1 - x0 to top - bottom
            paint(Finish.CLOTH) { box(x0 + w * 0.2, z0 - 0.002, x0 + w * 0.8, z1 + 0.002, bottom + h * 0.2, bottom + h * 0.46) }
            paint(Finish.ACCENT) { box(x0 + w * 0.42, z0 - 0.003, x0 + w * 0.66, z1 + 0.003, bottom + h * 0.40, bottom + h * 0.72) }
        }

        private companion object {
            const val SIDES = 20
        }
    }
}
