package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import io.github.marcdvci.dryrun.core.Verdict

/**
 * The colours of rehearsal-room tape. A verdict is never told by colour alone: clear routes are dashes,
 * tight spots a ring, stuck spots a cross.
 */
object Palette {
    const val CLEAR = "#2FC6A4"
    const val TIGHT = "#FFC933"
    const val STUCK = "#FF4B3E"
    const val TAPE = "#F4F7F8"
    const val INK = "#12323D"
    const val MOVED = "#5AA9FF"

    fun of(verdict: Verdict) =
        when (verdict) {
            Verdict.CLEAR -> CLEAR
            Verdict.TIGHT -> TIGHT
            Verdict.STUCK -> STUCK
        }

    fun colour(hex: String, alpha: Float = 1f): Color4 = Color4.fromSRGBHex(hex).let { Color4(it.red, it.green, it.blue, alpha) }

    fun tape(hex: String, opacity: Float = 0.94f): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(colour(hex, opacity))
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
        }

    fun clay(hex: String, roughness: Float = 0.85f): PhysicallyBasedMaterial =
        PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(colour(hex))
            setRoughness(roughness)
            setMetallic(0f)
            setCullingMode(MaterialCullingMode.NONE)
        }

    /** Fills the depth but not the picture. Whatever is drawn after it and stands behind it does not show. */
    fun hidden(): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0f, 0f, 0f, 0f))
            setDepthTest(true)
            setDepthWrite(true)
            setCullingMode(MaterialCullingMode.NONE)
        }

    fun picture(file: String, blending: BlendingMode): UnlitMaterial =
        UnlitMaterial.create(blending).apply {
            setBaseColorTexture(TextureResource.load("textures/$file"))
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
        }
}
