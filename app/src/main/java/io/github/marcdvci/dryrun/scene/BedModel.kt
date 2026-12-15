package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import io.github.marcdvci.dryrun.core.CareBed
import io.github.marcdvci.dryrun.core.Room

/** The hospital bed, at any scale: it stands where the engine has it, and can be taken hold of. */
class BedModel private constructor(val root: Entity) {
    fun stand(room: Room?) {
        val bed = room?.get(CareBed.ID)
        root.enabled = bed != null
        val pose = bed?.let(CareBed::poseOf) ?: return
        root.transform.setPosition(pose.position.at(0.0))
        root.transform.setEulerAngles(EulerAngles(0f, Math.toDegrees(pose.yaw).toFloat(), 0f))
    }

    private fun makeGrabbable() {
        val box = ShapeResource.createBox(Vector3(CareBed.WIDTH.toFloat(), CareBed.BOARD.toFloat(), CareBed.LENGTH.toFloat()))
        root.components.set(CollisionComponent(listOf(box.offsetByTranslation(Vector3(0f, CareBed.BOARD.toFloat() / 2, 0f))), PhysicsMaterialResource()))
        root.components.set(InteractableComponent())
        root.components.set(HoverEffectComponent())
    }

    companion object {
        suspend fun load(grabbable: Boolean): BedModel {
            val root = Entity()
            root.setName(CareBed.ID)
            root.addChild(Entity.loadSuspend("asset://models/bed.glb"))
            root.enabled = false
            return BedModel(root).also { if (grabbable) it.makeGrabbable() }
        }
    }
}
