package io.github.marcdvci.dryrun.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import kotlin.math.abs
import kotlin.math.min

/**
 * The sounds of the chair, played from the chair itself: tyres on the floor while it moves, and a knock when it
 * meets something. With the headset's spatial audio the knock comes from the corner where the chair is stuck.
 */
class ChairSounds {
    // Global: a sound otherwise goes with the first chair that played it, and changing chair would silence the next.
    private val roll = AudioResource.load("roll", "asset://sounds/roll.wav", LoadType.FROM_ASSETS).apply { toGlobal() }
    private val bump = AudioResource.load("bump", "asset://sounds/bump.wav", LoadType.FROM_ASSETS).apply { toGlobal() }
    private var rolling: AudioPlayerController? = null
    private var knock: Entity? = null
    private var travelled = 0.0
    private var volume = 0f

    /** Moves the sounds onto [chair], the one the person is watching. */
    fun follow(chair: Entity) {
        rolling?.stop()
        knock?.destroy(true)
        chair.components.set(source())
        rolling = chair.prepareAudio(roll).apply {
            setLoop(true)
            setVolume(0f)
            play()
        }
        // The knock has its own source, so it never cuts the rolling sound short.
        knock = Entity().also {
            it.components.set(source())
            chair.addChild(it)
        }
        volume = 0f
    }

    /** [metres] the chair just rolled, at room scale. */
    fun rolled(metres: Double, turned: Double) {
        travelled += abs(metres) + abs(turned) * 0.3
    }

    /** Called every frame: the rolling sound follows the speed and fades out when the chair stops. */
    fun tick(seconds: Double) {
        if (seconds <= 0) return
        val speed = travelled / seconds
        travelled = 0.0
        val target = min(1.0, speed / FULL_SPEED).toFloat() * LOUDEST
        volume += (target - volume) * min(1f, (seconds * 9).toFloat())
        rolling?.setVolume(volume.coerceIn(0f, 1f))
    }

    fun knock() {
        knock?.playAudio(bump)?.setVolume(0.9f)
    }

    fun stop() {
        rolling?.stop()
        rolling = null
        knock?.destroy(true)
        knock = null
        roll.close()
        bump.close()
    }

    private fun source() =
        ObjectAudioComponent(
            volume = 1.0f,
            Directivity(pattern = 0f, sharpness = 1f),
            distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
            reverbVolume = 0.35f,
        )

    private companion object {
        /** Walking pace pushing a chair, in metres a second: the rolling sound is at its loudest from here. */
        const val FULL_SPEED = 0.9
        const val LOUDEST = 0.55f
    }
}
