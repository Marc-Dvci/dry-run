package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Push
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.WheelTravel
import io.github.marcdvci.dryrun.core.castorYaw

/** A wheelchair model whose wheels turn and whose castors trail, at any scale. */
class ChairRig private constructor(val root: Entity, private val model: Entity, private val chair: Chair) {
    private val left = model.findEntity("wheel_left")
    private val right = model.findEntity("wheel_right")
    private val castors = listOf("castor_left", "castor_right").mapNotNull { model.findEntity(it) }
    private val castorWheels = listOf("castor_left_wheel", "castor_right_wheel").mapNotNull { model.findEntity(it) }
    private val stems = castors.map { c -> c.transform.position.let { Vec2(it.x.toDouble(), it.z.toDouble()) } }
    private val track = left?.let { l -> right?.let { r -> (r.transform.position.x - l.transform.position.x).toDouble() } } ?: 0.57

    private var leftAngle = 0.0
    private var rightAngle = 0.0
    private val castorYaws = DoubleArray(castors.size)
    private var castorAngle = 0.0

    fun place(pose: Pose, height: Double = 0.0) {
        root.transform.apply {
            setPosition(Vector3(pose.x.toFloat(), height.toFloat(), pose.z.toFloat()))
            setEulerAngles(EulerAngles(0f, Math.toDegrees(pose.yaw).toFloat(), 0f))
        }
    }

    /** Rolls the wheels by a small move. */
    fun roll(push: Push) {
        val travel = WheelTravel.of(push.rolled, push.turned, track)
        leftAngle -= Math.toDegrees(travel.left / chair.wheelRadius)
        rightAngle -= Math.toDegrees(travel.right / chair.wheelRadius)
        left?.transform?.setEulerAngles(EulerAngles(leftAngle.toFloat(), 0f, 0f))
        right?.transform?.setEulerAngles(EulerAngles(rightAngle.toFloat(), 0f, 0f))
        castorAngle -= Math.toDegrees((kotlin.math.abs(push.rolled) + kotlin.math.abs(push.turned) * 0.4) / chair.castorRadius)
        castors.forEachIndexed { i, c ->
            castorYaws[i] = castorYaw(stems[i], push.rolled, push.turned, castorYaws[i])
            c.transform.setEulerAngles(EulerAngles(0f, Math.toDegrees(castorYaws[i]).toFloat(), 0f))
        }
        castorWheels.forEach { it.transform.setEulerAngles(EulerAngles(castorAngle.toFloat(), 0f, 0f)) }
    }

    /** Lets a hand take hold of the chair. [room] widens the grip for a small model. */
    fun makeGrabbable(room: Double) {
        val w = (chair.width + room).toFloat()
        val h = (chair.handleHeight + room).toFloat()
        val l = (chair.length + room).toFloat()
        val ahead = -(chair.length / 2 - chair.rearOverhang).toFloat()
        root.components.set(
            CollisionComponent(
                listOf(ShapeResource.createBox(Vector3(w, h, l)).offsetByTranslation(Vector3(0f, h / 2, ahead))),
                PhysicsMaterialResource(),
            )
        )
        root.components.set(InteractableComponent())
        root.components.set(HoverEffectComponent())
    }

    fun destroy() = root.destroy(true)

    companion object {
        /** A soft shadow on the floor, which is what makes a drawn thing stand on a real one. */
        private fun shadow(chair: Chair): Entity {
            val w = chair.width.toFloat() + SHADOW_EDGE
            val l = chair.length.toFloat() + SHADOW_EDGE
            return ModelEntity(MeshResource.createPlane(w, l), Palette.picture("shadow.png", BlendingMode.TRANSPARENT)).also {
                it.transform.setPosition(Vector3(0f, 0.004f, -(chair.length / 2 - chair.rearOverhang).toFloat()))
                it.transform.setEulerAngles(EulerAngles(-90f, 0f, 0f))
            }
        }

        private const val SHADOW_EDGE = 0.30f

        suspend fun load(chair: Chair): ChairRig {
            val model = Entity.loadSuspend("asset://models/chair_${chair.id}.glb")
            val original = Chair.ALL.first { it.id == chair.id }
            val root = Entity()
            root.setName("chair")
            // A chair of other dimensions is the same model, stretched to them.
            model.transform.setScaleVector(
                Vector3((chair.width / original.width).toFloat(), 1f, (chair.length / original.length).toFloat())
            )
            root.addChild(model)
            root.addChild(shadow(chair))
            return ChairRig(root, model, chair)
        }
    }
}

internal val Entity.transform: TransformComponent
    get() = components[TransformComponent::class.java] ?: TransformComponent().also { components.set(it) }
