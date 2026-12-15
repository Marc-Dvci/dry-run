package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.Material
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Obstacle
import io.github.marcdvci.dryrun.core.Reach
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.state.Page
import io.github.marcdvci.dryrun.state.RehearsalState
import io.github.marcdvci.dryrun.state.marks

/**
 * Draws a rehearsal on a floor: tape round the furniture, the route in dashes, a ring or a cross where it
 * is tight. The same drawing is used twice, at life size on the real floor and on the miniature.
 */
class FloorDrawing(private val tape: Double, private val lift: Double, private val made: (Entity) -> Unit = {}) {
    val root = Entity()
    private val layers = HashMap<String, Entity>()
    private var drawn: Any? = null

    fun update(state: RehearsalState, showReach: Boolean) {
        val room = state.room ?: return
        val advised = state.advice?.change?.takeIf { state.page == Page.FIX }
        val key = listOf(room, state.result, state.marks(), state.reach?.takeIf { showReach }, state.moved, advised, state.touching.map { it.obstacle.id })
        if (key == drawn) return
        drawn = key
        furniture(room, state)
        route(state.result)
        marks(state)
        reach(state.reach.takeIf { showReach })
        advice(advised)
        touching(room, state.touching.map { it.obstacle.id }.toSet())
    }

    /** The piece a fix is about, in blue: where it stands, and where it would go. */
    private fun advice(change: Change?) {
        val piece = (change as? Change.Move)?.obstacle ?: (change as? Change.Remove)?.obstacle
        layer("advice", Palette.tape(Palette.MOVED)) {
            piece?.let { outline(it.hull.points, tape * 1.8, lift + 0.005) }
            (change as? Change.Move)?.let { outline(it.after.hull.points, tape, lift + 0.005) }
            (change as? Change.Remove)?.let { cross(it.obstacle.centre, 0.45, tape * 1.6, lift + 0.006) }
        }
    }

    /** What the chair is pressing against, in red, for as long as it is held there. */
    private fun touching(room: Room, ids: Set<String>) {
        layer("touching", Palette.tape(Palette.STUCK)) {
            room.obstacles.filter { it.id in ids }.forEach { outline(it.hull.points, tape * 1.8, lift + 0.007) }
        }
    }

    private fun furniture(room: Room, state: RehearsalState) {
        val moved = state.moved.map { it.first }.toSet() + setOfNotNull(state.bed?.id)
        val standing = room.obstacles.filter { it.isFurniture() }
        layer("furniture", Palette.tape(Palette.TAPE)) {
            standing.filter { it.id !in moved }.forEach { outline(it.hull.points, tape, lift) }
        }
        layer("moved", Palette.tape(Palette.MOVED)) {
            standing.filter { it.id in moved }.forEach { outline(it.hull.points, tape, lift + 0.001) }
        }
    }

    private fun route(result: TripResult?) {
        val poses = result?.drive?.poses.orEmpty()
        layer("route", Palette.tape(Palette.of(result?.verdict ?: Verdict.CLEAR))) {
            dashes(poses, tape * 1.1, tape * 3.5, tape * 2.2, lift + 0.002)
        }
    }

    private fun marks(state: RehearsalState) {
        val marks = state.marks()
        layer("stuck", Palette.tape(Palette.STUCK)) {
            marks.filter { it.verdict == Verdict.STUCK }.forEach { cross(it.pose.position, 0.55, tape * 1.6, lift + 0.004) }
        }
        layer("tight", Palette.tape(Palette.TIGHT)) {
            marks.filter { it.verdict == Verdict.TIGHT }.forEach { ring(it.pose.position, 0.28, tape * 1.2, lift + 0.004) }
        }
    }

    private fun reach(reach: Reach?) {
        layer("reach", Palette.tape(Palette.CLEAR, 0.30f)) { reach?.let { reach(it, Reach.CLEAR, lift - 0.001) } }
        layer("reach-tight", Palette.tape(Palette.TIGHT, 0.38f)) { reach?.let { reach(it, Reach.TIGHT, lift - 0.001) } }
    }

    private fun layer(name: String, material: Material, draw: MeshSketch.() -> Unit) {
        layers.remove(name)?.destroy(true)
        val mesh = MeshSketch().apply(draw).build(name) ?: return material.close()
        layers[name] = ModelEntity(mesh, material).also(made).also { root.addChild(it) }
    }
}

internal fun Obstacle.isFurniture() =
    kind !in setOf(Kind.WALL, Kind.WINDOW, Kind.CURTAIN, Kind.FLOOR_EDGE, Kind.DOOR) && hull.area() > 0.02
