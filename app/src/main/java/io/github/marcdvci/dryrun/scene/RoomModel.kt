package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.CareBed
import io.github.marcdvci.dryrun.core.Finish
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Obstacle
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.ScanPiece
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.pointInOutline
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The scanned room as an architect's model, built from the same triangles the headset measured. On the table its
 * walls are cut low so one can look in, and loose furniture can be picked up and slid. At life size it is what one
 * sees from the seat of the chair.
 */
class RoomModel(private val scan: ScannedRoom, private val size: Size) {
    /**
     * [thickness] is that of a wall, which the headset knows only as a surface. On the table it is thick enough to be
     * seen; at life size it stands where it was measured, so a doorway of 60 cm is 60 cm wide.
     */
    enum class Size(val walls: Double, val furniture: Double, val thickness: Double, val tape: Double, val lift: Double) {
        TABLETOP(walls = 0.42, furniture = 1.20, thickness = 0.07, tape = 0.07, lift = 0.02),
        LIFE(walls = 2.5, furniture = 2.5, thickness = 0.004, tape = 0.045, lift = 0.006),
    }

    /** Holds everything in room coordinates; scaled as a whole. */
    val root = Entity()
    val drawing = FloorDrawing(size.tape, size.lift)
    private val furniture = HashMap<String, Entity>()

    /** The bed that came with the chair. The scan knows nothing of it. */
    private var bed: BedModel? = null
    private val room: Room = scan.room

    val scale = if (size == Size.LIFE) 1.0 else min(WIDEST / (room.maxX - room.minX), DEEPEST / (room.maxZ - room.minZ)).coerceAtMost(0.12)
    val centre = Vec2((room.minX + room.maxX) / 2, (room.minZ + room.maxZ) / 2)

    init {
        slab()
        for (o in room.obstacles) {
            val entity = (if (size == Size.LIFE) dressed(o) else clay(o)) ?: continue
            entity.setName(o.id)
            if (size == Size.TABLETOP && o.movable && o.isFurniture()) entity.makeSlidable(o)
            furniture[o.id] = entity
            root.addChild(entity)
        }
        faces()
        if (size == Size.LIFE) dress(scan.trim, Finish.WALL).forEach(root::addChild)
        root.addChild(drawing.root)
        root.transform.setScaleVector(Vector3(scale.toFloat()))
    }

    /** A piece in one colour, as a model maker would cut it. */
    private fun clay(o: Obstacle): Entity? {
        val sketch = MeshSketch()
        if (o.kind == Kind.WALL) sketch.walls(o)
        else {
            val ceiling = if (o.isFurniture()) size.furniture else size.walls
            val pieces = scan.pieces[o.id].orEmpty()
            for (p in pieces) sketch.scan(p, scan.floorHeight, ceiling)
            // A tall cabinet is closed where it was cut.
            if (o.kind == Kind.CABINET && pieces.any { it.maxY - scan.floorHeight > ceiling }) for (s in o.slabs.filter { ceiling > it.bottom && ceiling < it.top }) for (p in s.parts) if (p.points.size > 2) sketch.flat(p.points, ceiling)
        }
        return sketch.build(o.id)?.let { ModelEntity(it, Palette.clay(tint(o))) }
    }

    /** A piece as it looks from the seat: in its own materials where they are known, or else in what such a thing is usually made of. */
    private fun dressed(o: Obstacle): Entity? {
        if (o.kind != Kind.WALL) {
            val parts = dress(scan.pieces[o.id].orEmpty(), o.finish())
            return if (parts.isEmpty()) null else Entity().also { whole -> parts.forEach(whole::addChild) }
        }
        val mesh = MeshSketch(Palette.run { Finish.WALL.span }).apply { walls(o) }.build(o.id) ?: return null
        val wall = ModelEntity(mesh, Palette.surface(Finish.WALL))
        // A skirting board along its foot, on both sides.
        val board = MeshSketch(1.0)
        for (s in o.slabs.filter { it.bottom < SKIRTING }) for (p in s.parts) board.skirting(p.points)
        board.build("skirting")?.let { wall.addChild(ModelEntity(it, Palette.surface(Finish.PAINT))) }
        return wall
    }

    private fun MeshSketch.skirting(points: List<Vec2>) {
        val edges = if (points.size < 3) listOf(points.first() to points.last()) else points.indices.map { points[it] to points[(it + 1) % points.size] }
        // None in the short sides of a doorway.
        for ((a, b) in edges) if (a.distanceTo(b) > 0.15) slab(a, b, size.thickness + 2 * BOARD, 0.0, SKIRTING)
    }

    /** A scanned wall is only a surface: draw what the engine made of it, on the table low enough to look over. */
    private fun MeshSketch.walls(o: Obstacle) {
        for (s in o.slabs.filter { it.bottom < Size.TABLETOP.walls }) for (p in s.parts) block(p, size.walls, size.thickness)
    }

    /** One entity for each material that [pieces] are made of. */
    private fun dress(pieces: List<ScanPiece>, unless: Finish): List<Entity> {
        val known = pieces.flatMap { it.finishes.orEmpty() }.distinct()
        return known.ifEmpty { listOf(unless) }.mapNotNull { finish ->
            val sketch = MeshSketch(Palette.run { finish.span })
            for (p in pieces) sketch.scan(p, scan.floorHeight, size.walls, finish.takeIf { known.isNotEmpty() })
            sketch.build(finish.name.lowercase())?.let { ModelEntity(it, Palette.surface(finish)) }
        }
    }

    private fun Obstacle.finish() =
        when (kind) {
            Kind.BED -> Finish.LINEN
            Kind.SOFA -> Finish.CLOTH
            Kind.TABLE, Kind.CHAIR -> Finish.WOOD
            Kind.CABINET -> if (movable) Finish.WOOD else Finish.PAINT
            Kind.PLANT -> Finish.LEAF
            Kind.DOOR -> Finish.DOOR
            Kind.CURTAIN -> Finish.LINEN
            Kind.WINDOW -> Finish.GLASS
            Kind.LAMP, Kind.SCREEN -> Finish.DARK
            Kind.BATH, Kind.TOILET, Kind.BASIN -> Finish.CERAMIC
            else -> Finish.PAINT
        }

    private fun slab() {
        val floor = MeshSketch(Palette.PLANKS_SPAN.takeIf { size == Size.LIFE })
        val rim = room.floor
        for (t in io.github.marcdvci.dryrun.core.triangulate(rim)) floor.flat(t.points, 0.0)
        for (i in rim.indices) {
            val a = rim[i]
            val b = rim[(i + 1) % rim.size]
            val (at, ab) = a.at(0.0) to a.at(-THICKNESS)
            val (bt, bb) = b.at(0.0) to b.at(-THICKNESS)
            floor.triangle(at, bt, bb)
            floor.triangle(at, bb, ab)
        }
        floor.build("floor")?.let { root.addChild(ModelEntity(it, if (size == Size.LIFE) Palette.planks() else Palette.clay(FLOOR))) }
        // From the seat the planks show the floor moving.
        if (size == Size.TABLETOP) grid()
    }

    /** The walls the headset knows only as planes, with their doorways open. */
    private fun faces() {
        val life = size == Size.LIFE
        val walls = MeshSketch(1.0.takeIf { life })
        val board = MeshSketch(1.0)
        for (w in scan.walls) {
            val bottom = maxOf(w.bottom - scan.floorHeight, 0.0)
            val top = minOf(w.top - scan.floorHeight, size.walls)
            if (top > bottom) walls.slab(w.a, w.b, size.thickness, bottom, top)
            if (life && bottom < SKIRTING) board.skirting(listOf(w.a, w.b))
        }
        walls.build("walls")?.let { root.addChild(ModelEntity(it, if (life) Palette.surface(Finish.WALL) else Palette.clay(WALL))) }
        board.build("skirting")?.let { root.addChild(ModelEntity(it, Palette.surface(Finish.PAINT))) }
    }

    /** Lines a metre apart, so distances can be read. */
    private fun grid() {
        val lines = MeshSketch()
        val w = size.tape * 0.22
        fun line(a: Vec2, b: Vec2) {
            val steps = (a.distanceTo(b) / 0.1).toInt()
            val inside = (0 until steps).filter { i -> listOf(i, i + 1).all { pointInOutline(a + (b - a) * (it.toDouble() / steps), room.floor) } }
            for (run in inside.runs()) lines.strip(a + (b - a) * (run.first.toDouble() / steps), a + (b - a) * ((run.last + 1.0) / steps), w, size.lift * 0.4)
        }
        for (x in ceil(room.minX).toInt()..floor(room.maxX).toInt()) line(Vec2(x.toDouble(), room.minZ), Vec2(x.toDouble(), room.maxZ))
        for (z in ceil(room.minZ).toInt()..floor(room.maxZ).toInt()) line(Vec2(room.minX, z.toDouble()), Vec2(room.maxX, z.toDouble()))
        lines.build("grid")?.let { root.addChild(ModelEntity(it, Palette.clay(GRID))) }
    }

    /** Neighbouring numbers, joined. */
    private fun List<Int>.runs(): List<IntRange> = fold(ArrayList()) { out, i ->
        if (out.isNotEmpty() && out.last().last == i - 1) out[out.size - 1] = out.last().first..i else out.add(i..i)
        out
    }

    /** Moves the pieces to where [room] has them now. */
    fun update(room: Room) {
        for ((id, entity) in furniture) {
            val before = scan.room[id] ?: continue
            val now = room[id]
            entity.enabled = now != null
            val by = now?.let { it.centre - before.centre } ?: continue
            entity.transform.setPosition(by.at(0.0))
        }
        bed?.stand(room)
    }

    fun bring(bed: BedModel) {
        this.bed = bed
        root.addChild(bed.root)
    }

    fun owner(hit: Entity?): String? {
        var e = hit
        while (e != null) {
            val name = e.getName()
            if (name in furniture || name == CareBed.ID) return name
            e = e.getParent()
        }
        return null
    }

    private fun Entity.makeSlidable(o: Obstacle) {
        val h = o.hull
        val w = max(h.maxX - h.minX, 0.35).toFloat()
        val d = max(h.maxZ - h.minZ, 0.35).toFloat()
        val t = min(o.top, size.furniture).toFloat()
        val box = ShapeResource.createBox(Vector3(w, t, d)).offsetByTranslation(Vector3(o.centre.x.toFloat(), t / 2, o.centre.z.toFloat()))
        components.set(CollisionComponent(listOf(box), PhysicsMaterialResource()))
        components.set(InteractableComponent())
        components.set(HoverEffectComponent())
    }

    private fun tint(o: Obstacle) =
        when {
            o.kind == Kind.DOOR -> "#7FB7C9"
            o.kind == Kind.WINDOW || o.kind == Kind.CURTAIN -> "#C9DCE2"
            o.kind == Kind.PLANT -> "#8FBF9F"
            o.movable && o.isFurniture() -> "#F0B99A"
            else -> WALL
        }

    companion object {
        /**
         * The real furniture and walls as a shape that is never drawn but hides what is behind it, so the full-size
         * chair goes behind the real sofa instead of showing through it.
         */
        fun occluder(scan: ScannedRoom): Entity? {
            val sketch = MeshSketch()
            for (o in scan.room.obstacles) for (p in scan.pieces[o.id].orEmpty()) sketch.scan(p, scan.floorHeight, TALLEST)
            for (w in scan.walls) sketch.upright(w.a, w.b, w.bottom - scan.floorHeight, w.top - scan.floorHeight)
            return sketch.build("occluder")?.let { ModelEntity(it, Palette.hidden()) }
        }

        private const val TALLEST = 2.6
        private const val WIDEST = 0.95
        private const val DEEPEST = 0.56
        private const val SKIRTING = 0.08
        private const val BOARD = 0.012
        private const val THICKNESS = 0.18
        private const val WALL = "#E9EDEF"
        private const val GRID = "#AEB9BE"
        private const val FLOOR = "#CBD3D6"
    }
}
