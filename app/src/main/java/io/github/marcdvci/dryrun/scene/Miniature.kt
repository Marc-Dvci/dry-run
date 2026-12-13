package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Obstacle
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Vec2
import kotlin.math.max
import kotlin.math.min

/**
 * The scanned room as an architect's model, built from the same triangles the headset measured. Walls are
 * cut at chest height so one can look in, and loose furniture can be picked up and slid.
 */
class Miniature(private val scan: ScannedRoom) {
    /** Holds everything in room coordinates; scaled down as a whole. */
    val root = Entity()
    val drawing = FloorDrawing(tape = 0.07, lift = 0.02)
    private val furniture = HashMap<String, Entity>()
    private val room: Room = scan.room

    val scale = min(WIDEST / (room.maxX - room.minX), DEEPEST / (room.maxZ - room.minZ)).coerceAtMost(0.12)
    val centre = Vec2((room.minX + room.maxX) / 2, (room.minZ + room.maxZ) / 2)

    init {
        slab()
        for (o in room.obstacles) {
            val sketch = MeshSketch()
            if (o.kind == Kind.WALL) {
                // A scanned wall is only a surface: draw what the engine made of it, low enough to look over.
                for (s in o.slabs.filter { it.bottom < WALL_HEIGHT }) for (p in s.parts) sketch.block(p, WALL_HEIGHT, WALL_THICKNESS)
            } else {
                val ceiling = if (o.isFurniture()) FURNITURE_CUT else WALL_HEIGHT
                for (p in scan.pieces[o.id].orEmpty()) sketch.scan(p, scan.floorHeight, ceiling)
            }
            val mesh = sketch.build(o.id) ?: continue
            val entity = ModelEntity(mesh, Palette.clay(tint(o)))
            entity.setName(o.id)
            if (o.movable && o.isFurniture()) entity.makeSlidable(o)
            furniture[o.id] = entity
            root.addChild(entity)
        }
        root.addChild(drawing.root)
        root.transform.setScaleVector(Vector3(scale.toFloat()))
    }

    private fun slab() {
        val floor = MeshSketch()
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
        floor.build("floor")?.let { root.addChild(ModelEntity(it, Palette.clay(FLOOR))) }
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
    }

    fun owner(hit: Entity?): String? {
        var e = hit
        while (e != null) {
            val name = e.getName()
            if (name in furniture) return name
            e = e.getParent()
        }
        return null
    }

    private fun Entity.makeSlidable(o: Obstacle) {
        val h = o.hull
        val w = max(h.maxX - h.minX, 0.35).toFloat()
        val d = max(h.maxZ - h.minZ, 0.35).toFloat()
        val t = min(o.top, FURNITURE_CUT).toFloat()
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
            else -> "#E9EDEF"
        }

    private companion object {
        const val WIDEST = 0.95
        const val DEEPEST = 0.56
        const val WALL_HEIGHT = 0.42
        const val WALL_THICKNESS = 0.07
        const val FURNITURE_CUT = 1.20
        const val THICKNESS = 0.18
        const val FLOOR = "#CBD3D6"
    }
}
