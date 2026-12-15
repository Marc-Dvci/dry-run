package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.CareBed
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Push
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.sense.RoomScanner
import io.github.marcdvci.dryrun.state.RehearsalState
import io.github.marcdvci.dryrun.state.marks

/** Owns every entity on the Stage. All calls come from the main thread. */
class RehearsalScene {
    var scanner: RoomScanner? = null

    /** Its axes are those of the Stage, with the origin on the floor under the person. */
    private val stage = Entity()

    /** The real floor: room coordinates at life size. */
    private val floor = Entity()
    private val behind = Behind()
    private val drawing = FloorDrawing(tape = 0.045, lift = 0.006, made = behind::hides)

    /** Holds the miniature at waist height in front of the person. */
    private val stand = Entity()
    private var miniature: RoomModel? = null
    private var occluder: Entity? = null
    private var scan: ScannedRoom? = null
    private val seat = Seat(stage)
    private var deck: Entity? = null
    private var tray: Entity? = null
    private var lifeSize: ChairRig? = null
    private var toy: ChairRig? = null

    /** The hospital bed, on the real floor and on the model. */
    private var bed: BedModel? = null
    private var toyBed: BedModel? = null
    private var labels: List<Entity> = emptyList()
    private var pose = Pose(0.0, 0.0, 0.0)
    private var sounds: ChairSounds? = null
    private var real = true

    fun attach(content: SpatialViewContent, deck: Entity?, tray: Entity?, labels: List<Entity>) {
        content.addEntity(stage)
        // A SpatialView has its origin in the middle of its box; the scan is in Stage coordinates.
        stage.transform.setPosition(stage.convertPositionFrom(Vector3(0f, 0f, 0f), null))
        stage.addChild(sun)
        stage.addChild(floor)
        floor.addChild(drawing.root)
        stage.addChild(stand)
        deck?.let {
            // Behind the miniature and just above it, square to the person: look up to read, down to push.
            it.transform.setPosition(Vector3(STAND_ASIDE, CARD_FOOT, CARD_AHEAD))
            it.transform.setScaleVector(Vector3(CARD_SCALE))
            stage.addChild(it)
        }
        this.deck = deck
        tray?.let {
            stage.addChild(it)
            it.enabled = false
        }
        this.tray = tray
        this.labels = labels
        labels.forEach {
            floor.addChild(it)
            it.enabled = false
            // Labels turn to whoever is reading them.
            it.components.set(LookAtComponent().apply { setViewerAsTarget() })
        }
    }

    fun furnish(scan: ScannedRoom, real: Boolean) {
        this.real = real
        this.scan = scan
        miniature?.root?.destroy(true)
        occluder?.destroy(true)
        occluder = if (real) behind.first { RoomModel.occluder(scan) }.also(floor::addChild) else null
        floor.transform.setPosition(Vector3(0f, scan.floorHeight.toFloat(), 0f))
        val model = RoomModel(scan, RoomModel.Size.TABLETOP)
        // Measured from where the person stands, not from the scanned floor: a scan can find its biggest floor on a
        // raised platform (40 cm up in the emulator's bedroom), and the model must stay at the same height in hand.
        stand.transform.setPosition(Vector3(STAND_ASIDE, STAND_HEIGHT.toFloat(), STAND_AHEAD))
        stand.transform.setEulerAngles(EulerAngles(STAND_TILT, 0f, 0f))
        model.root.transform.setPosition((model.centre * -model.scale).at(0.0))
        stand.addChild(model.root)
        miniature = model
        toy?.let { model.root.addChild(it.root) }
        toyBed?.let(model::bring)
    }

    /** Loads the bed the first time one is asked for. */
    suspend fun bringBed() {
        if (bed != null) return
        val full = BedModel.load(grabbable = true)
        behind.hides(full.root)
        floor.addChild(full.root)
        bed = full
        toyBed = BedModel.load(grabbable = true).also { miniature?.bring(it) }
        seat.bed = BedModel.load(grabbable = false)
    }

    suspend fun seat(chair: Chair) {
        val big = ChairRig.load(chair)
        val small = ChairRig.load(chair)
        lifeSize?.destroy()
        toy?.destroy()
        behind.hides(big.root)
        big.makeGrabbable(0.0)
        small.makeGrabbable(0.9)
        floor.addChild(big.root)
        miniature?.root?.addChild(small.root)
        lifeSize = big
        toy = small
        place(pose)
        // The sounds come from the chair being watched: the full-size one in a real room, the toy on the sample flat.
        val sounds = sounds ?: runCatching { ChairSounds() }.getOrNull()?.also { this.sounds = it }
        sounds?.follow(if (real) big.root else small.root)
    }

    /** Daylight from behind the left shoulder: it gives the model its shadows, on the table and around the seat. */
    private val sun =
        Entity().also {
            it.components.set(DirectionalLightComponent(Color4(1f, 0.95f, 0.88f, 1f), SUNLIGHT, castsShadowEnabled = true))
            it.transform.setEulerAngles(EulerAngles(-55f, -35f, 0f))
        }

    /** The chair has just met something. */
    fun knock() = sounds?.knock()

    fun tick(seconds: Double) {
        sounds?.tick(seconds)
        seat.tick(seconds)
    }

    /** Puts the person in the chair, or back in their room with the model in front of them. */
    private fun sit(down: Boolean) {
        if (down == seat.taken) return
        val chair = lifeSize ?: return
        if (down) {
            seat.take(scan ?: return, chair.root, tray)
            // It stands still over the home, and the home turns about the person.
            seat.light(sun)
            chair.offerRims()
        } else {
            seat.leave()
            chair.withdrawRims()
            floor.addChild(chair.root)
            stage.addChild(sun)
        }
        place(pose)
        stand.enabled = !down
        deck?.enabled = !down
        tray?.enabled = down
        sounds?.follow(if (real || down) chair.root else toy?.root ?: chair.root)
    }

    fun place(p: Pose) {
        pose = p
        if (seat.taken) seat.place(p) else lifeSize?.place(p)
        toy?.place(p, 0.01)
    }

    fun roll(push: Push) {
        lifeSize?.roll(push)
        toy?.roll(push)
        sounds?.rolled(push.rolled, push.turned)
    }

    fun update(state: RehearsalState) {
        sit(state.seated)
        seat.update(state)
        if (state.seated) {
            floor.enabled = false
            return
        }
        // The sample flat is not the room around the person: only its miniature is shown.
        floor.enabled = state.real
        if (state.real) drawing.update(state, showReach = false)
        bed?.stand(state.room)
        miniature?.drawing?.update(state, showReach = true)
        state.room?.let { miniature?.update(it) }
        val marks = state.marks()
        labels.forEachIndexed { i, label ->
            val mark = marks.getOrNull(i)
            label.enabled = mark != null
            mark?.let { label.transform.setPosition(it.pose.position.at(LABEL_LIFT)) }
        }
    }

    /** Turns a hand movement in the view's space into a movement over the floor of what is held. */
    fun overFloor(held: Held, from: Vector3, to: Vector3): Vec2 {
        val ground = if (held.onMiniature) miniature?.root ?: floor else floor
        val a = ground.convertPositionFrom(from, stage)
        val b = ground.convertPositionFrom(to, stage)
        return Vec2((b.x - a.x).toDouble(), (b.z - a.z).toDouble())
    }

    fun grab(hit: Entity?): Held? {
        if (hit == null || seat.taken) return null
        if (hit.within(toy?.root)) return Held.ChairHeld(onMiniature = true)
        if (hit.within(lifeSize?.root)) return Held.ChairHeld(onMiniature = false)
        if (hit.within(bed?.root)) return Held.Furniture(CareBed.ID, onMiniature = false)
        return miniature?.owner(hit)?.let { Held.Furniture(it, onMiniature = true) }
    }

    /** The wheel of the chair one sits in that [hit] belongs to. */
    fun rim(hit: Entity?): Rim? = if (hit == null || !seat.taken) null else lifeSize?.rim(hit)

    /**
     * How far a hand has pushed a wheel ahead. The chair does not turn under the person, so ahead is always -z. A hand
     * on the rim goes over its top, and only its way ahead counts. A hand that pinches from afar, or a mouse, also
     * pushes ahead by going up.
     */
    fun ahead(by: Vector3, onTheRim: Boolean): Double = (-by.z + if (onTheRim) 0f else by.y).toDouble()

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
        sounds?.stop()
        stage.destroy(true)
    }

    private companion object {
        const val STAND_HEIGHT = 1.16
        const val STAND_AHEAD = -1.05f
        const val STAND_ASIDE = 0.12f

        /** Tipped toward the person, like a drafting table. */
        const val STAND_TILT = 24f
        /** In lux: enough for clear shadows without bleaching the white walls. */
        const val SUNLIGHT = 2200f
        const val LABEL_LIFT = 0.42

        /**
         * The foot of the cue card. The tilt raises the far edge of the miniature to 1.27 m and its tallest pieces to
         * about 1.40 m; seen from standing eyes, the card clears them from 1.42 m.
         */
        const val CARD_FOOT = 1.42f
        const val CARD_AHEAD = -1.52f
        const val CARD_SCALE = 1.9f
    }
}
