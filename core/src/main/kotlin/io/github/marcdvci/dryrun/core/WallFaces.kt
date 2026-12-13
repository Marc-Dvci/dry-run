package io.github.marcdvci.dryrun.core

/** An upright rectangle: a stretch of wall from [a] to [b], between two heights in the scan's own frame. */
data class WallFace(val a: Vec2, val b: Vec2, val bottom: Double, val top: Double)

/**
 * The faces of the walls, with their doorways left open. A scan's mesh can miss a wall that its planes have; the
 * planes run straight across a door, though one can see through it.
 */
fun wallFaces(planes: List<ScanPlane>, pieces: List<ScanPiece>): List<WallFace> {
    val doors =
        planes.filter { it.label in OPEN && !it.level }.map { Opening(it.outline) } +
            pieces.filter { it.label in OPEN }.map { Opening(it.vertices) }
    return planes.filter { it.label == "WALL" && !it.level && it.outline.size > 2 }.flatMap { wall ->
        val plan = wall.outline.map { it.plan }
        val a = plan.maxBy { it.distanceTo(plan[0]) }
        val b = plan.maxBy { it.distanceTo(a) }
        val length = a.distanceTo(b)
        if (length < 0.02) return@flatMap emptyList()
        val along = (b - a).normalized()
        val bottom = wall.outline.minOf { it.y }
        val top = wall.outline.maxOf { it.y }
        val faces = ArrayList<WallFace>()
        var from = 0.0
        for (d in doors.mapNotNull { it.on(a, along, length) }.sortedBy { it.from }) {
            if (d.from > from) faces.add(WallFace(a + along * from, a + along * d.from, bottom, top))
            // What is above a door is wall again.
            val left = maxOf(from, d.from)
            if (d.to > left && top > d.top + 0.02) faces.add(WallFace(a + along * left, a + along * d.to, d.top, top))
            from = maxOf(from, d.to)
        }
        if (from < length) faces.add(WallFace(a + along * from, b, bottom, top))
        faces
    }
}

private val OPEN = setOf("DOOR", "OPENING")

/** How far from the face of a wall its door can stand: the depth of a frame. */
private const val FRAME = 0.35

private class Gap(val from: Double, val to: Double, val top: Double)

private class Opening(private val points: List<Vec3>) {
    /** The stretch of the wall from [a] along [way] that this door takes up, or null when it is not in this wall. */
    fun on(a: Vec2, way: Vec2, length: Double): Gap? {
        val side = Vec2(-way.z, way.x)
        val middle = points.map { it.plan }.reduce { p, q -> p + q } * (1.0 / points.size)
        if (kotlin.math.abs((middle - a).dot(side)) > FRAME) return null
        val at = points.map { (it.plan - a).dot(way) }
        val from = at.min().coerceAtLeast(0.0)
        val to = at.max().coerceAtMost(length)
        return if (to - from < 0.3) null else Gap(from, to, points.maxOf { it.y })
    }
}
