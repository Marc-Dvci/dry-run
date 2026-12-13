package io.github.marcdvci.dryrun.core

/** Small rooms with a known answer, used across the tests. Lengths are metres. */
internal object Rooms {
    const val INCH = 0.0254

    fun box(width: Double, depth: Double) =
        listOf(Vec2(0.0, 0.0), Vec2(width, 0.0), Vec2(width, depth), Vec2(0.0, depth))

    fun block(id: String, x0: Double, z0: Double, x1: Double, z1: Double, kind: Kind = Kind.CABINET, top: Double = 1.0, bottom: Double = 0.0) =
        Obstacle(id, kind, listOf(Vec2(x0, z0), Vec2(x1, z0), Vec2(x1, z1), Vec2(x0, z1)), bottom, top)

    fun place(name: String, x: Double, z: Double, vararg yaws: Double) =
        Place(name, name, (if (yaws.isEmpty()) doubleArrayOf(0.0) else yaws).map { Pose(x, z, it) })

    /** A 5 x 4 m room cut in two by a wall with one opening of [width], centred at x = 2.5. */
    fun doorway(width: Double): Room {
        val half = width / 2
        return Room(
            "doorway",
            box(5.0, 4.0),
            listOf(
                block("left wall", 0.0, 1.95, 2.5 - half, 2.05, Kind.WALL, 2.4),
                block("right wall", 2.5 + half, 1.95, 5.0, 2.05, Kind.WALL, 2.4),
            ),
        )
    }

    val south = place("south", 2.5, 3.3, 0.0)
    val north = place("north", 2.5, 0.9, 0.0)

    /** An L-shaped corridor, both arms [width] wide. */
    fun corner(width: Double): Room =
        Room(
            "corner",
            listOf(
                Vec2(0.0, 0.0),
                Vec2(4.0, 0.0),
                Vec2(4.0, width),
                Vec2(width, width),
                Vec2(width, 4.0),
                Vec2(0.0, 4.0),
            ),
            emptyList(),
        )
}
