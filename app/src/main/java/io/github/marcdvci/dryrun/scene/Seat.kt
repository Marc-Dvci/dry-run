package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.DynamicShadowComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.state.RehearsalState

/**
 * A trip as seen from the seat of the chair. The person keeps still; the model of their home, at life size, moves
 * past them. Their eyes are put at the height of someone seated, whether they stand or sit. The sky and the chair
 * stay with the person, which gives the eye something that does not move.
 */
class Seat(private val stage: Entity) {
    private val root = Entity()

    /** The home, in room coordinates. */
    private val home = Entity()
    private val head = AnchorEntity(AnchorTarget.createCameraTarget())
    private var model: RoomModel? = null
    private var built: ScannedRoom? = null
    private var opacity = 0f

    /** The bed as seen from the seat. */
    var bed: BedModel? = null
        set(value) {
            field = value
            value?.let { model?.bring(it) }
        }

    var taken = false
        private set

    init {
        stage.addChild(head)
        stage.addChild(root)
        root.addChild(home)
        home.addChild(skylight())
        val sky = ModelEntity(MeshResource.createSphere(SKY), Palette.picture("sky.png", BlendingMode.OPAQUE))
        // The sun stands outside the sky, and would otherwise be shut out.
        sky.components.set(DynamicShadowComponent(castsShadowEnabled = false, receivesShadowEnabled = false))
        root.addChild(sky)
        root.enabled = false
    }

    /** Sits the person down in [chair], which then stays around them, and [tray] comes to hand. */
    fun take(scan: ScannedRoom, chair: Entity, tray: Entity?) {
        if (built !== scan) {
            model?.root?.destroy(true)
            model = RoomModel(scan, RoomModel.Size.LIFE).also { m ->
                home.addChild(m.root)
                bed?.let(m::bring)
            }
            built = scan
        }
        val eyes = eyes()
        root.transform.setPosition(Vector3(eyes.x, eyes.y - Chair.EYE_HEIGHT.toFloat(), eyes.z + BEHIND_EYES))
        root.addChild(chair)
        chair.transform.setPosition(Vector3(0f, 0f, 0f))
        chair.transform.setEulerAngles(EulerAngles(0f, 0f, 0f))
        tray?.let {
            it.transform.setPosition(Vector3(eyes.x, eyes.y - TRAY_BELOW_EYES, eyes.z - TRAY_AHEAD))
            it.transform.setEulerAngles(EulerAngles(-TRAY_TILT, 0f, 0f))
            it.transform.setScaleVector(Vector3(TRAY_SCALE))
        }
        root.enabled = true
        taken = true
        opacity = 0f
        fade()
    }

    /** What the sky adds where the sun does not reach: from the other side, and without shadows. */
    private fun skylight() =
        Entity().also {
            it.components.set(DirectionalLightComponent(Color4(0.93f, 0.97f, 1f, 1f), SKYLIGHT, castsShadowEnabled = false))
            it.transform.setEulerAngles(EulerAngles(-38f, 160f, 0f))
        }

    /** Hangs [sun] over the home instead of over the person. */
    fun light(sun: Entity) = home.addChild(sun)

    fun leave() {
        root.enabled = false
        taken = false
    }

    /** Moves the home so that the chair, which does not move, stands at [pose] in it. */
    fun place(pose: Pose) {
        val seen = pose.inverse()
        home.transform.setPosition(Vector3(seen.x.toFloat(), 0f, seen.z.toFloat()))
        home.transform.setEulerAngles(EulerAngles(0f, Math.toDegrees(seen.yaw).toFloat(), 0f))
    }

    fun update(state: RehearsalState) {
        if (!taken) return
        model?.drawing?.update(state, showReach = false)
        state.room?.let { model?.update(it) }
    }

    /** The home fades in over the real room, so the change of place is not a jump. */
    fun tick(seconds: Double) {
        if (!taken || opacity >= 1f) return
        opacity = (opacity + (seconds / FADE).toFloat()).coerceAtMost(1f)
        fade()
    }

    private fun fade() {
        if (opacity >= 1f) root.components.remove(OpacityControllerComponent::class.java)
        else root.components.set(OpacityControllerComponent(opacity))
    }

    /** Where the person's eyes are, on the Stage. */
    private fun eyes(): Vector3 {
        val at = stage.convertPositionFrom(Vector3(0f, 0f, 0f), head)
        return if (at.y in 0.6f..2.3f) at else Vector3(0f, STANDING, 0f)
    }

    private companion object {
        const val SKY = 40f

        /** In lux, about a third of the sun. */
        const val SKYLIGHT = 700f
        const val FADE = 0.7

        /** Standing eyes, until the headset has told where they are. */
        const val STANDING = 1.6f

        /** The axle of the chair is this far behind the eyes of the person in it. */
        const val BEHIND_EYES = 0.12f
        /** Near and narrower than the chair, so it fits wherever the chair does. */
        const val TRAY_AHEAD = 0.55f
        const val TRAY_BELOW_EYES = 0.305f
        const val TRAY_TILT = 26f
        const val TRAY_SCALE = 0.66f
    }
}
