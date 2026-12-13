package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial

/**
 * Lets the real room hide what is drawn behind it. The scan's own shapes are drawn first, into the depth only; the
 * full-size chair and the tape on the floor come after, and fail the depth test wherever a real thing is nearer.
 *
 * The order between two entities can only be set for see-through materials, so the chair is drawn as one, at full
 * opacity and still writing its own depth.
 */
class Behind {
    private val group = DrawOrderGroup.create()

    /**
     * The real things, drawn before everything given to [hides]. The SDK's guide says the larger number is drawn
     * first and the emulator draws the smaller one first, so there is one at each end: the early one does the work,
     * and the late one changes nothing.
     */
    fun first(real: () -> Entity?): Entity =
        Entity().also { both ->
            for (order in listOf(BEFORE, AFTER)) real()?.let {
                it.components.set(DrawOrderGroupComponent(group, order))
                both.addChild(it)
            }
        }

    /** [drawn] goes behind the real things that stand in front of it. */
    fun hides(drawn: Entity) {
        drawn.components[ModelComponent::class.java]?.let { model ->
            for (m in model.materials) if (m is PhysicallyBasedMaterial) {
                m.setBlendingMode(BlendingMode.TRANSPARENT)
                m.setDepthTest(true)
                m.setDepthWrite(true)
            }
            drawn.components.set(DrawOrderGroupComponent(group, BETWEEN))
        }
        for (child in drawn.getChildren()) hides(child)
    }

    private companion object {
        const val BEFORE = 0
        const val BETWEEN = 1
        const val AFTER = 2
    }
}
