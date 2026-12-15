package io.github.marcdvci.dryrun.core

import java.util.stream.Collectors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A point of the scanned room in metres: x right, y up, z toward the viewer. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    val plan
        get() = Vec2(x, z)
}

/** What a surface is made of, for drawing only. No measurement looks at it. */
enum class Finish {
    WALL,
    PAINT,
    WOOD,
    CLOTH,
    LINEN,
    ACCENT,
    CERAMIC,
    TILE,
    METAL,
    GLASS,
    DOOR,
    CLAY,
    LEAF,
    DARK,
}

/**
 * A piece of the scanned room: a mesh and the label scene understanding gave it ("SOFA", "DOOR", ...).
 * [triangles] holds three indices into [vertices] per triangle. [finishes] has one entry per triangle where they are
 * known, as in the sample flat; a headset reports shapes and labels only.
 */
class ScanPiece(val id: String, val label: String, val vertices: List<Vec3>, val triangles: IntArray, val finishes: List<Finish>? = null) {
    val minY = vertices.minOf { it.y }
    val maxY = vertices.maxOf { it.y }

    /** The hull seen from above. */
    val plan: ConvexPolygon by lazy { ConvexPolygon.of(vertices.map { it.plan }) }

    /** Whether [other] lies mostly over or inside this piece of furniture. */
    fun covers(other: ScanPiece): Boolean =
        label !in setOf("WALL", "UNKNOWN", "DOOR", "WINDOW", "CURTAIN", "CABINET") &&
            other.plan.area() < plan.area() &&
            other.vertices.count { plan.signedDistance(it.plan) < 0.03 } > other.vertices.size * 0.6

    inline fun forEachTriangle(visit: (Vec3, Vec3, Vec3) -> Unit) = forEachFinished { a, b, c, _ -> visit(a, b, c) }

    inline fun forEachFinished(visit: (Vec3, Vec3, Vec3, Finish?) -> Unit) {
        for (i in 0 until triangles.size / 3) {
            visit(vertices[triangles[i * 3]], vertices[triangles[i * 3 + 1]], vertices[triangles[i * 3 + 2]], finishes?.get(i))
        }
    }
}

/** A flat surface of the scan: a table top, a door. [outline] runs round its edge. */
class ScanPlane(val id: String, val label: String, val outline: List<Vec3>, val level: Boolean)

/**
 * The room a scan turned into, with each obstacle linked to the pieces it was made from, and the [walls] one cannot
 * see through. [trim] is drawn and never measured: what hangs on a wall or lies flat on the floor.
 */
data class ScannedRoom(
    val room: Room,
    val floorHeight: Double,
    val pieces: Map<String, List<ScanPiece>>,
    val walls: List<WallFace> = emptyList(),
    val trim: List<ScanPiece> = emptyList(),
)

/**
 * Turns a labelled scan into a [Room]: finds the floor, slices everything into the layer that meets the
 * wheels and the layer that meets the body of a chair, and leaves out what a chair passes under.
 */
class RoomBuilder(private val pieces: List<ScanPiece>, private val planes: List<ScanPlane> = emptyList()) {

    fun build(name: String): ScannedRoom? {
        val floor = floorHeight() ?: return null
        val outline = floorOutline(floor) ?: return null
        val standing = pieces.filter { it.label !in NOT_IN_THE_WAY && it.maxY - floor > LOWEST && it.minY - floor < HIGHEST }
        val groups = group(standing, floor)
        val sources = LinkedHashMap<String, List<ScanPiece>>()
        val obstacles = ArrayList<Obstacle>()
        // Slicing thousands of triangles is most of the work, and one thing never depends on another.
        val sliced =
            groups
                .parallelStream()
                .map { g -> kindOf(g.first().label).let { k -> k to LAYERS.flatMap { (bottom, top) -> slabs(g, k, floor, bottom, top) } } }
                .collect(Collectors.toList())
        for ((g, made) in groups.zip(sliced)) {
            val (kind, slabs) = made
            if (slabs.isEmpty()) continue
            val id = "${kind.name.lowercase()}-${obstacles.count { it.kind == kind } + 1}"
            val built = Obstacle(id, kind, slabs)
            val height = g.first().maxY - floor
            obstacles.add(built.copy(name = nameOf(kind, height, built.hull), movable = isMovable(kind, height, built.hull)))
            sources[id] = g
        }
        return ScannedRoom(Room(name, outline, obstacles, surfaces = surfaces(obstacles, floor)), floor, sources, wallFaces(planes, pieces))
    }

    /** Table tops that the mesh labels as part of something else, such as a kitchen island. */
    private fun surfaces(obstacles: List<Obstacle>, floor: Double): List<Surface> =
        planes
            .filter { it.level && it.label == "TABLE" && it.outline.size > 2 }
            .mapNotNull { p ->
                val hull = ConvexPolygon.of(p.outline.map { it.plan })
                val height = p.outline.sumOf { it.y } / p.outline.size - floor
                val known = obstacles.any { it.kind == Kind.TABLE && it.hull.contains(hull.centre) }
                if (known || height !in 0.6..1.1 || hull.area() < 0.3) null
                else Surface(p.id, if (height > 0.82) "high table" else "dining table", hull, height)
            }

    /** The height that holds the largest area labelled as floor. */
    private fun floorHeight(): Double? {
        val area = HashMap<Int, Double>()
        for (p in pieces) if (p.label == "FLOOR") p.forEachTriangle { a, b, c ->
            val flat = abs((b.plan - a.plan).cross(c.plan - a.plan)) / 2
            area.merge(Math.round((a.y + b.y + c.y) / 3 * 50).toInt(), flat, Double::plus)
        }
        return area.maxByOrNull { it.value }?.let { it.key / 50.0 }
    }

    private fun floorOutline(height: Double): List<Vec2>? {
        val raster = Raster.around(pieces.filter { it.label == "FLOOR" }.flatMap { it.vertices }.map { it.plan }) ?: return null
        for (p in pieces) if (p.label == "FLOOR") p.forEachTriangle { a, b, c ->
            if (abs(a.y - height) < 0.03 && abs(b.y - height) < 0.03 && abs(c.y - height) < 0.03) {
                raster.fill(listOf(a.plan, b.plan, c.plan))
            }
        }
        return raster.regions().maxByOrNull { it.cells }?.let { simplify(it.outline, 0.03) }
    }

    /** Things that rest on other things belong to them: the vase moves with the table. */
    private fun group(standing: List<ScanPiece>, floor: Double): List<List<ScanPiece>> {
        val onFloor = standing.filter { it.minY - floor < ON_THE_FLOOR || kindOf(it.label).let { k -> k != Kind.OTHER && !k.movable } }
        // A throw that hangs from the sofa reaches the floor, but it is part of the sofa.
        val grounded = onFloor.filterNot { p -> kindOf(p.label) == Kind.OTHER && onFloor.any { it !== p && it.covers(p) } }
        val groups = grounded.map { mutableListOf(it) }
        for (p in standing - grounded.toSet()) {
            val c = p.vertices.map { it.plan }.let { v -> Vec2(v.sumOf { it.x } / v.size, v.sumOf { it.z } / v.size) }
            val under =
                groups
                    .filter { g -> g[0].label != "WALL" && g[0].maxY > p.minY - 0.12 && g[0].minY < p.minY + 0.02 }
                    .firstOrNull { g -> g[0].plan.signedDistance(c) < 0.02 }
            if (under != null) under.add(p)
        }
        return groups
    }

    private fun slabs(group: List<ScanPiece>, kind: Kind, floor: Double, bottom: Double, top: Double): List<Slab> {
        val cut = ArrayList<List<Vec3>>()
        for (p in group) p.forEachTriangle { a, b, c ->
            val inside = clip(listOf(a, b, c), floor + bottom, floor + top)
            if (inside.isNotEmpty()) cut.add(inside)
        }
        if (cut.isEmpty()) return emptyList()
        val raster = Raster.around(cut.flatten().map { it.plan }) ?: return emptyList()
        cut.forEach { t -> raster.fill(t.map { it.plan }) }
        val regions = raster.regions().filter { it.cells >= 2 }
        // A ring of walls or skirting encloses a room: filling it would block the room itself.
        val enclosing = regions.any { it.holeCells * RASTER * RASTER > LARGEST_HOLE && it.holeCells > it.cells * 2 }
        if (enclosing && kind in setOf(Kind.WALL, Kind.OTHER)) return walls(cut).map { Slab(it, bottom, top) }
        val tolerance = if (kind == Kind.CURTAIN || kind == Kind.WINDOW || kind == Kind.PLANT) 0.05 else 0.025
        val corners = cut.flatten().map { it.plan }
        return regions.map { Slab(trueOutline(simplify(it.outline, tolerance), corners.filter { c -> it.holds(c) }), bottom, top) }
    }

    /**
     * The raster finds which triangles belong together, but its cells fatten every shape. The measured corners
     * put the outline back where the scan saw it.
     */
    private fun trueOutline(rough: List<Vec2>, corners: List<Vec2>): List<Vec2> {
        if (corners.size < 3) return rough
        val hull = ConvexPolygon.of(corners)
        val filled = abs(signedArea(rough)) / ConvexPolygon.of(rough).area()
        if (hull.points.size > 2 && filled > 0.95) return hull.points
        val snapped =
            rough.map { p ->
                val c = corners.minBy { it.distanceTo(p) }
                if (c.distanceTo(p) < SNAP) c else p
            }
        val clean = snapped.filterIndexed { i, p -> p.distanceTo(snapped[(i + 1) % snapped.size]) > 1e-6 }
        // A thin wall can collapse onto a line; then its rough shape is the better one.
        return if (clean.size >= 3 && abs(signedArea(clean)) > 1e-5) clean else rough
    }

    /** Upright triangles seen from above are lines; lines that continue each other become one. */
    private fun walls(cut: List<List<Vec3>>): List<List<Vec2>> {
        val lines = HashMap<Triple<Int, Int, Int>, MutableList<Pair<Double, Double>>>()
        val axes = HashMap<Triple<Int, Int, Int>, Pair<Vec2, Vec2>>()
        for (t in cut) {
            val plan = t.map { it.plan }
            var a = plan[0]
            var b = plan[0]
            for (p in plan) for (q in plan) if (p.distanceTo(q) > a.distanceTo(b)) {
                a = p
                b = q
            }
            if (a.distanceTo(b) < 0.01) continue
            var along = (b - a).normalized()
            if (along.x < -1e-6 || abs(along.x) <= 1e-6 && along.z < 0) along = -along
            val side = Vec2(-along.z, along.x)
            val key =
                Triple(
                    Math.round(Math.toDegrees(kotlin.math.atan2(along.z, along.x))).toInt(),
                    Math.round(a.dot(side) * 100).toInt(),
                    0,
                )
            axes.putIfAbsent(key, along to side * a.dot(side))
            val (axis, _) = axes.getValue(key)
            val s = a.dot(axis)
            val e = b.dot(axis)
            lines.getOrPut(key) { ArrayList() }.add(min(s, e) to max(s, e))
        }
        return lines.flatMap { (key, spans) ->
            val (axis, offset) = axes.getValue(key)
            val merged = ArrayList<Pair<Double, Double>>()
            for (s in spans.sortedBy { it.first }) {
                val last = merged.lastOrNull()
                if (last != null && s.first <= last.second + 0.03) merged[merged.size - 1] = last.first to max(last.second, s.second)
                else merged.add(s)
            }
            merged.filter { it.second - it.first > 0.03 }.map { listOf(axis * it.first + offset, axis * it.second + offset) }
        }
    }

    private fun kindOf(label: String): Kind =
        when (label) {
            "WALL", "VIRTUAL_WALL", "BEAM" -> Kind.WALL
            "DOOR", "OPENING" -> Kind.DOOR
            "WINDOW" -> Kind.WINDOW
            "STAIRWAY" -> Kind.STAIRS
            "REFRIGERATOR" -> Kind.FRIDGE
            "WASHING_MACHINE" -> Kind.WASHER
            else -> Kind.entries.firstOrNull { it.name == label } ?: Kind.OTHER
        }

    private fun nameOf(kind: Kind, height: Double, hull: ConvexPolygon): String {
        val area = hull.area()
        return when (kind) {
            Kind.TABLE ->
                when {
                    height > 0.65 && area > 0.7 -> "dining table"
                    height > 0.65 -> "desk"
                    area > 0.45 -> "coffee table"
                    else -> "side table"
                }
            Kind.CHAIR -> if (area > 0.55) "armchair" else if (height < 0.6) "stool" else "chair"
            Kind.CABINET -> if (height in 0.7..1.1 && area > 0.7) "counter" else "cabinet"
            Kind.LAMP -> "floor lamp"
            else -> kind.label
        }
    }

    /** Kitchens and fitted cupboards stay where they are. */
    private fun isMovable(kind: Kind, height: Double, hull: ConvexPolygon) =
        when (kind) {
            Kind.CABINET -> height < 1.6 && hull.area() < 0.8
            else -> kind.movable
        }

    private companion object {
        val NOT_IN_THE_WAY = setOf("FLOOR", "CEILING", "WALL_ART", "HUMAN")
        const val LOWEST = 0.02

        /** Nothing above this height over the floor meets a person in a chair. */
        const val HIGHEST = 1.30
        const val ON_THE_FLOOR = 0.12
        const val LARGEST_HOLE = 0.35
        const val SNAP = 0.05
        const val RASTER = Raster.CELL

        /** The layer of wheels, feet and knees, then the layer of armrests, handles and head. */
        val LAYERS = listOf(LOWEST to Chair.KNEE_HEIGHT, Chair.KNEE_HEIGHT to HIGHEST)
    }
}

/** The part of a triangle between two heights. */
fun clip(shape: List<Vec3>, bottom: Double, top: Double): List<Vec3> {
    fun half(points: List<Vec3>, keep: (Vec3) -> Double): List<Vec3> {
        val out = ArrayList<Vec3>(points.size + 1)
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val da = keep(a)
            val db = keep(b)
            if (da >= 0) out.add(a)
            if (da > 0 && db < 0 || da < 0 && db > 0) {
                val t = da / (da - db)
                out.add(Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t))
            }
        }
        return out
    }
    return half(half(shape) { it.y - bottom }) { top - it.y }
}

/** A floor plan in small cells, used to merge thousands of triangles into a few outlines. */
internal class Raster private constructor(private val x0: Double, private val z0: Double, private val nx: Int, private val nz: Int) {
    private val on = BooleanArray(nx * nz)

    fun fill(shape: List<Vec2>) {
        val poly = ConvexPolygon.of(shape)
        val ax = index(poly.minX, x0)
        val bx = index(poly.maxX, x0)
        for (iz in index(poly.minZ, z0)..index(poly.maxZ, z0)) for (ix in ax..bx) {
            if (ix !in 0 until nx || iz !in 0 until nz || on[iz * nx + ix]) continue
            val c = Vec2(x0 + (ix + 0.5) * CELL, z0 + (iz + 0.5) * CELL)
            if (poly.signedDistance(c) <= HALF) on[iz * nx + ix] = true
        }
    }

    private fun index(v: Double, origin: Double) = floor((v - origin) / CELL).toInt()

    inner class Region(val outline: List<Vec2>, val cells: Int, val holeCells: Int, private val mine: BooleanArray) {
        fun holds(p: Vec2): Boolean {
            val ix = index(p.x, x0)
            val iz = index(p.z, z0)
            return (-1..1).any { dz -> (-1..1).any { dx -> ix + dx in 0 until nx && iz + dz in 0 until nz && mine[(iz + dz) * nx + ix + dx] } }
        }
    }

    fun regions(): List<Region> {
        val seen = BooleanArray(on.size)
        val out = ArrayList<Region>()
        for (start in on.indices) {
            if (!on[start] || seen[start]) continue
            val members = flood(start, seen) { on[it] }
            val mine = BooleanArray(on.size)
            members.forEach { mine[it] = true }
            out.add(Region(trace(mine, start), members.size, holes(mine), mine))
        }
        return out
    }

    private inline fun flood(start: Int, seen: BooleanArray, inside: (Int) -> Boolean): List<Int> {
        val found = ArrayList<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(start)
        seen[start] = true
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            found.add(i)
            val x = i % nx
            val z = i / nx
            for ((dx, dz) in SIDES) {
                val px = x + dx
                val pz = z + dz
                if (px !in 0 until nx || pz !in 0 until nz) continue
                val n = pz * nx + px
                if (!seen[n] && inside(n)) {
                    seen[n] = true
                    queue.add(n)
                }
            }
        }
        return found
    }

    /** Cells that are surrounded by the region but not part of it. */
    private fun holes(mine: BooleanArray): Int {
        val outside = BooleanArray(mine.size)
        // The raster has an empty border, so the first cell is always outside.
        flood(0, outside) { !mine[it] }
        return mine.indices.count { !mine[it] && !outside[it] }
    }

    /** Walks around the outside of a region along the cell edges. */
    private fun trace(mine: BooleanArray, start: Int): List<Vec2> {
        fun at(x: Int, z: Int) = x in 0 until nx && z in 0 until nz && mine[z * nx + x]
        // [start] is the first cell met in reading order, so the edge above it is on the outside.
        var x = start % nx
        var z = start / nx
        val sx = x
        val sz = z
        var d = 0
        val points = ArrayList<Vec2>()
        do {
            points.add(Vec2(x0 + x * CELL, z0 + z * CELL))
            x += SIDES[d].first
            z += SIDES[d].second
            // The two cells ahead of this corner, to the left and right of the walking direction.
            val (l, r) =
                when (d) {
                    0 -> at(x, z - 1) to at(x, z)
                    1 -> at(x, z) to at(x - 1, z)
                    2 -> at(x - 1, z) to at(x - 1, z - 1)
                    else -> at(x - 1, z - 1) to at(x, z - 1)
                }
            d = if (l) (d + 3) % 4 else if (r) d else (d + 1) % 4
        } while (x != sx || z != sz || d != 0)
        return points
    }

    companion object {
        const val CELL = 0.02

        /**
         * An upright side seen from above is a line. One that runs exactly between two rows of cells belongs to both:
         * left to rounding it would belong to neither, and the thing would fall out of the plan.
         */
        private const val HALF = CELL * 0.5 + 1e-7
        private val SIDES = listOf(1 to 0, 0 to 1, -1 to 0, 0 to -1)

        fun around(points: List<Vec2>): Raster? {
            if (points.isEmpty()) return null
            val x0 = points.minOf { it.x } - 2 * CELL
            val z0 = points.minOf { it.z } - 2 * CELL
            val nx = ceil((points.maxOf { it.x } - x0) / CELL).toInt() + 3
            val nz = ceil((points.maxOf { it.z } - z0) / CELL).toInt() + 3
            return Raster(x0, z0, nx, nz)
        }
    }
}

/** Douglas-Peucker on a closed outline: keeps every corner that matters more than [tolerance]. */
fun simplify(outline: List<Vec2>, tolerance: Double): List<Vec2> {
    if (outline.size < 5) return outline
    val far = outline.indices.maxBy { outline[it].distanceTo(outline[0]) }
    fun reduce(from: Int, to: Int, out: MutableList<Vec2>) {
        val a = outline[from]
        val b = outline[to % outline.size]
        var worst = -1
        var distance = tolerance
        for (i in from + 1 until to) {
            val d = distanceToSegment(outline[i], a, b)
            if (d > distance) {
                distance = d
                worst = i
            }
        }
        if (worst < 0) {
            out.add(a)
        } else {
            reduce(from, worst, out)
            reduce(worst, to, out)
        }
    }
    val out = ArrayList<Vec2>()
    reduce(0, far, out)
    reduce(far, outline.size, out)
    return if (out.size >= 3) out else outline
}
