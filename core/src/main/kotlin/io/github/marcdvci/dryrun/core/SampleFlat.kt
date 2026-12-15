package io.github.marcdvci.dryrun.core

/**
 * A small flat to rehearse in when there is no scan: a bedroom, a bathroom behind a 63 cm door, a hall with a
 * shoe cabinet, and a living room. It is built as a labelled scan and goes through the same [RoomBuilder].
 */
object SampleFlat {
    private const val WALL = 0.10
    private const val CEILING = 2.5
    private const val LINTEL = 2.04

    /** Clear width of a 63 cm door once it stands open. */
    const val BATHROOM_DOOR = 0.60
    const val WIDTH = 8.4
    const val DEPTH = 4.9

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

    fun build(): ScannedRoom = RoomBuilder(scan()).build("Sample flat")!!

    private fun Builder.floor() = piece("FLOOR") { slab(0.0, 0.0, WIDTH, DEPTH, 0.0, 0.0) }

    private fun Builder.walls() =
        piece("WALL") {
            wall(0.0, 0.0, WIDTH, WALL)
            wall(0.0, DEPTH - WALL, WIDTH, DEPTH)
            wall(0.0, 0.0, WALL, DEPTH)
            wall(WIDTH - WALL, 0.0, WIDTH, DEPTH)
            // Bedroom | bathroom | living room.
            wall(3.4, 0.0, 3.5, 3.7)
            wall(5.4, 0.0, 5.5, 3.7)
            // Towards the hall, with a door to each room.
            door(0.0, 3.4, at = 2.33, clear = 0.90)
            door(3.5, 5.4, at = 4.05, clear = BATHROOM_DOOR)
            door(5.5, WIDTH, at = 5.75, clear = 0.93)
        }

    private fun Builder.bedroom() {
        piece("BED") {
            box(0.75, 0.14, 2.15, 0.20, 0.0, 1.05)
            box(0.75, 0.20, 2.15, 2.14, 0.12, 0.48)
            box(0.84, 0.26, 1.40, 0.62, 0.48, 0.60)
            box(1.50, 0.26, 2.06, 0.62, 0.48, 0.60)
        }
        piece("TABLE") { table(0.20, 0.18, 0.62, 0.58, 0.50) }
        piece("CABINET") { box(0.12, 2.55, 1.35, 3.12, 0.0, 2.05) }
        piece("CHAIR") { chair(2.95, 0.55, facing = -1.0) }
    }

    private fun Builder.bathroom() {
        piece("TOILET") {
            box(3.56, 0.12, 3.94, 0.30, 0.0, 0.80)
            box(3.58, 0.30, 3.92, 0.74, 0.0, 0.42)
        }
        piece("BASIN") {
            box(4.42, 0.12, 5.02, 0.56, 0.72, 0.86)
            box(4.66, 0.12, 4.78, 0.30, 0.0, 0.72)
        }
        piece("BATH") { box(4.62, 1.45, 5.38, 2.95, 0.0, 0.56) }
    }

    private fun Builder.hall() {
        piece("CABINET") { box(5.05, 4.45, 6.05, 4.79, 0.0, 0.92) }
        piece("DOOR") { box(8.26, 3.86, 8.31, 4.76, 0.0, 2.04) }
        piece("PLANT") {
            box(0.16, 4.46, 0.46, 4.76, 0.0, 0.34)
            box(0.22, 4.52, 0.40, 4.70, 0.34, 1.15)
        }
    }

    private fun Builder.living() {
        piece("SOFA") {
            box(5.70, 0.14, 7.70, 0.36, 0.0, 0.84)
            box(5.70, 0.36, 7.70, 0.98, 0.10, 0.44)
            box(5.70, 0.14, 5.86, 0.98, 0.0, 0.62)
            box(7.54, 0.14, 7.70, 0.98, 0.0, 0.62)
        }
        piece("TABLE") { table(6.15, 1.28, 7.15, 1.82, 0.40) }
        piece("TABLE") { table(7.40, 2.45, 8.26, 3.30, 0.75) }
        piece("CHAIR") { chair(7.85, 2.52, facing = 1.0) }
        piece("WINDOW") { box(8.28, 1.0, 8.32, 2.2, 0.9, 2.2) }
    }

    /** Collects boxes into labelled pieces. Heights are metres over the floor. */
    private class Builder {
        val pieces = ArrayList<ScanPiece>()
        private val vertices = ArrayList<Vec3>()
        private val triangles = ArrayList<Int>()

        fun piece(label: String, draw: Builder.() -> Unit) {
            vertices.clear()
            triangles.clear()
            draw()
            pieces.add(ScanPiece("sample-${pieces.size}", label, vertices.toList(), triangles.toIntArray()))
        }

        fun slab(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double) {
            val at = vertices.size
            for (y in if (bottom == top) listOf(top) else listOf(bottom, top)) {
                vertices += listOf(Vec3(x0, y, z0), Vec3(x1, y, z0), Vec3(x1, y, z1), Vec3(x0, y, z1))
            }
            fun quad(a: Int, b: Int, c: Int, d: Int) = triangles.addAll(listOf(a, b, c, a, c, d).map { it + at })
            if (bottom == top) {
                quad(0, 3, 2, 1)
                return
            }
            quad(4, 7, 6, 5)
            quad(0, 1, 2, 3)
            for (i in 0 until 4) quad(i, i + 4, (i + 1) % 4 + 4, (i + 1) % 4)
        }

        fun box(x0: Double, z0: Double, x1: Double, z1: Double, bottom: Double, top: Double) = slab(x0, z0, x1, z1, bottom, top)

        fun wall(x0: Double, z0: Double, x1: Double, z1: Double) = box(x0, z0, x1, z1, 0.0, CEILING)

        /** A wall along the hall from [x0] to [x1] with one opening that starts at [at]. */
        fun door(x0: Double, x1: Double, at: Double, clear: Double) {
            wall(x0, 3.7, at, 3.8)
            wall(at + clear, 3.7, x1, 3.8)
            box(at, 3.7, at + clear, 3.8, LINTEL, CEILING)
        }

        fun table(x0: Double, z0: Double, x1: Double, z1: Double, height: Double) {
            box(x0, z0, x1, z1, height - 0.035, height)
            for (x in listOf(x0 + 0.03, x1 - 0.08)) for (z in listOf(z0 + 0.03, z1 - 0.08)) {
                box(x, z, x + 0.05, z + 0.05, 0.0, height - 0.035)
            }
        }

        fun chair(x: Double, z: Double, facing: Double) {
            box(x - 0.21, z - 0.21, x + 0.21, z + 0.21, 0.43, 0.47)
            for (dx in listOf(-0.20, 0.16)) for (dz in listOf(-0.20, 0.16)) box(x + dx, z + dz, x + dx + 0.04, z + dz + 0.04, 0.0, 0.43)
            if (facing == 0.0) box(x - 0.21, z - 0.21, x - 0.18, z + 0.21, 0.47, 0.88)
            else if (facing > 0) box(x - 0.21, z - 0.21, x + 0.21, z - 0.18, 0.47, 0.88)
            else box(x - 0.21, z + 0.18, x + 0.21, z + 0.21, 0.47, 0.88)
        }
    }
}
