package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Push
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.sense.RoomScanner
import io.github.marcdvci.dryrun.state.RehearsalState

/** Owns every entity on the Stage. All calls come from the main thread. */
class RehearsalScene {
    var scanner: RoomScanner? = null

    /** Its axes are those of the Stage, with the origin on the floor under the person. */
    private val stage = Entity()

    /** The real floor: room coordinates at life size. */
    private val floor = Entity()
    private val drawing = FloorDrawing(tape = 0.045, lift = 0.006)

    /** Holds the miniature at waist height in front of the person. */
    private val stand = Entity()
    private var miniature: Miniature? = null
    private var lifeSize: ChairRig? = null
    private var toy: ChairRig? = null
    private var pose = Pose(0.0, 0.0, 0.0)

    fun attach(content: SpatialViewContent, deck: Entity?) {
        content.addEntity(stage)
        // A SpatialView has its origin in the middle of its box; the scan is in Stage coordinates.
        stage.transform.setPosition(stage.convertPositionFrom(Vector3(0f, 0f, 0f), null))
        stage.addChild(floor)
        floor.addChild(drawing.root)
        stage.addChild(stand)
        deck?.let {
            it.transform.setPosition(Vector3(-0.78f, 1.42f, -1.15f))
            it.transform.setEulerAngles(EulerAngles(0f, 32f, 0f))
            stage.addChild(it)
        }
    }

    fun furnish(scan: ScannedRoom) {
        miniature?.root?.destroy(true)
        floor.transform.setPosition(Vector3(0f, scan.floorHeight.toFloat(), 0f))
        val model = Miniature(scan)
        stand.transform.setPosition(Vector3(0f, (scan.floorHeight + STAND_HEIGHT).toFloat(), STAND_AHEAD))
        model.root.transform.setPosition((model.centre * -model.scale).at(0.0))
        stand.addChild(model.root)
        miniature = model
        toy?.let { model.root.addChild(it.root) }
    }

    suspend fun seat(chair: Chair) {
        val big = ChairRig.load(chair)
        val small = ChairRig.load(chair)
        lifeSize?.destroy()
        toy?.destroy()
        big.makeGrabbable(0.0)
        small.makeGrabbable(0.9)
        floor.addChild(big.root)
        miniature?.root?.addChild(small.root)
        lifeSize = big
        toy = small
        place(pose)
    }

    fun place(p: Pose) {
        pose = p
        lifeSize?.place(p)
        toy?.place(p, 0.01)
    }

    fun roll(push: Push) {
        lifeSize?.roll(push)
        toy?.roll(push)
    }

    fun update(state: RehearsalState) {
        drawing.update(state, showReach = false)
        miniature?.drawing?.update(state, showReach = true)
        state.room?.let { miniature?.update(it) }
    }

    fun grab(hit: Entity?): Held? {
        if (hit == null) return null
        if (hit.within(toy?.root)) return Held.ChairHeld(miniature?.scale ?: 1.0)
        if (hit.within(lifeSize?.root)) return Held.ChairHeld(1.0)
        val small = miniature ?: return null
        return small.owner(hit)?.let { Held.Furniture(it, small.scale) }
    }

    private fun Entity.within(owner: Entity?): Boolean {
        if (owner == null) return false
        var e: Entity? = this
        while (e != null) {
            if (e.id == owner.id) return true
            e = e.getParent()
        }
        return false
    }

    fun destroy() {
        stage.destroy(true)
    }

    private companion object {
        const val STAND_HEIGHT = 0.92
        const val STAND_AHEAD = -0.95f
    }
}
