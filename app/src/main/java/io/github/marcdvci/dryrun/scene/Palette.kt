package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import io.github.marcdvci.dryrun.core.Finish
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

    /** A home at life size: what [finish] looks like from the seat of the chair. */
    fun surface(finish: Finish): PhysicallyBasedMaterial =
        clay(finish.tint, finish.roughness).apply {
            finish.picture?.let { setBaseColorTexture(TextureResource.load("textures/$it")) }
            if (finish == Finish.METAL) setMetallic(0.8f)
            // Less daylight reaches the foot of a wall than the middle of it. White boards stay white.
            if (finish != Finish.PAINT) setAmbientOcclusionTextureParameter(MaterialTextureParameter(TextureResource.load("textures/shade.png"), uvIndex = 1))
        }

    /** The metres one picture of the material covers. */
    val Finish.span: Double
        get() =
            when (picture) {
                OAK -> 1.83
                WEAVE -> 0.54
                else -> 1.0
            }

    private val Finish.picture: String?
        get() =
            when (this) {
                Finish.WOOD -> OAK
                Finish.CLOTH, Finish.LINEN, Finish.ACCENT -> WEAVE
                Finish.TILE -> "tile.png"
                else -> null
            }

    private val Finish.tint: String
        get() =
            when (this) {
                Finish.WALL -> "#DCE5E6"
                Finish.PAINT -> "#F6F7F7"
                Finish.WOOD, Finish.TILE -> "#FFFFFF"
                Finish.CLOTH -> "#6F95A3"
                Finish.LINEN -> "#F1F3F4"
                Finish.ACCENT -> "#E8703A"
                Finish.CERAMIC -> "#F7F9FA"
                Finish.METAL -> "#B9C0C4"
                Finish.GLASS -> "#CFE8F2"
                Finish.DOOR -> "#5F97A8"
                Finish.CLAY -> "#C9744D"
                Finish.LEAF -> "#4F8A5F"
                Finish.DARK -> "#2E3538"
            }

    private val Finish.roughness: Float
        get() =
            when (this) {
                Finish.CERAMIC, Finish.GLASS -> 0.15f
                Finish.METAL, Finish.TILE -> 0.35f
                Finish.WOOD -> 0.55f
                else -> 0.9f
            }

    /** Planks under the chair, 1.7 m to a picture. */
    fun planks(): PhysicallyBasedMaterial = clay("#FFFFFF", 0.5f).apply { setBaseColorTexture(TextureResource.load("textures/floor.jpg")) }

    const val PLANKS_SPAN = 1.7
    private const val OAK = "oak.jpg"
    private const val WEAVE = "weave.jpg"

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
