package io.github.marcdvci.dryrun.scene

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.platform.containers.closeStage
import com.pico.spatial.ui.platform.containers.openWindowContainer
import io.github.marcdvci.dryrun.BuildConfig
import io.github.marcdvci.dryrun.DryRunApplication
import io.github.marcdvci.dryrun.day.PlannerClient
import io.github.marcdvci.dryrun.HOME
import io.github.marcdvci.dryrun.core.SampleFlat
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.wrapAngle
import io.github.marcdvci.dryrun.sense.RoomScanner
import io.github.marcdvci.dryrun.state.MAX_MARKS
import io.github.marcdvci.dryrun.state.Playback
import io.github.marcdvci.dryrun.state.Step
import io.github.marcdvci.dryrun.state.marks
import io.github.marcdvci.dryrun.ui.CARD_HEIGHT
import io.github.marcdvci.dryrun.ui.CARD_WIDTH
import io.github.marcdvci.dryrun.ui.Deck
import io.github.marcdvci.dryrun.ui.SqueezeLabel
import io.github.marcdvci.dryrun.ui.TRAY_HEIGHT
import io.github.marcdvci.dryrun.ui.TRAY_WIDTH
import io.github.marcdvci.dryrun.ui.Tray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The rehearsal in the real room. A miniature of the room stands in front of the person; its toy chair and
 * the life-size chair on the real floor are the same chair, so pushing one moves the other.
 */
@Composable
fun RehearsalStage() {
    val rehearsal = DryRunApplication.rehearsal
    val state by rehearsal.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scene = remember { RehearsalScene() }
    val planner = remember { PlannerClient(BuildConfig.PLANNER_URL) }
    // One size for every question: a panel keeps the size of whatever it showed first.
    val deckSize = panelSize(CARD_WIDTH.dp, CARD_HEIGHT.dp)
    val traySize = panelSize(TRAY_WIDTH.dp, TRAY_HEIGHT.dp)
    val labelSize = panelSize(Dp.Unspecified, Dp.Unspecified)
    var content by remember { mutableStateOf<SpatialViewContent?>(null) }

    DisposableEffect(Unit) {
        val scanner = RoomScanner()
        scene.scanner = scanner
        if (rehearsal.state.value.real) {
            rehearsal.look()
            scanner.start()
        }
        onDispose {
            scanner.stop()
            rehearsal.onRoll = {}
            rehearsal.leave()
            scene.destroy()
        }
    }

    LaunchedEffect(Unit) {
        val room =
            if (rehearsal.state.value.real) scene.scanner?.room(rehearsal::saw)
            else withContext(Dispatchers.Default) { SampleFlat.build() }
        // Without a scan there is still something to rehearse in.
        val real = rehearsal.state.value.real && room != null
        rehearsal.enter(room ?: withContext(Dispatchers.Default) { SampleFlat.build() }, real)
    }

    LaunchedEffect(state.scan, content != null) { if (content != null) state.scan?.let { scene.furnish(it, state.real) } }
    LaunchedEffect(state.chair, state.scan) {
        if (state.scan == null) return@LaunchedEffect
        scene.seat(state.chair)
        rehearsal.onRoll = scene::roll
    }
    LaunchedEffect(Unit) { rehearsal.pose.collect { scene.place(it) } }
    LaunchedEffect(state.bed != null) {
        if (state.bed == null) return@LaunchedEffect
        scene.bringBed()
        scene.update(rehearsal.state.value)
    }

    // How long the engine took, for the log.
    LaunchedEffect(state.working) {
        if (!state.working) return@LaunchedEffect
        val begun = System.nanoTime()
        val what = if (state.adviceWanted) "a fix" else "every trip"
        rehearsal.state.first { !it.working }
        Log.i("DryRun", "$what in ${(System.nanoTime() - begun) / 1_000_000} ms")
    }

    // A knock each time the chair meets something new, and the rolling sound kept in step with its speed.
    val touching = state.touching.map { it.obstacle.id }.toSet()
    var touched by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(touching) {
        if ((touching - touched).isNotEmpty()) scene.knock()
        touched = touching
    }
    // How far the drive pad on the tray is pushed: ahead, and to the right, from -1 to 1.
    val pad = remember { mutableStateOf(Vec2.ZERO) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = (now - last) / 1e9
            scene.tick(seconds)
            if (pad.value != Vec2.ZERO) rehearsal.drive(pad.value, seconds)
            last = now
        }
    }

    // Plays the selected trip, from above or from the seat, up to the thing that stops the chair.
    LaunchedEffect(state.take, state.playing) {
        val result = state.result ?: return@LaunchedEffect
        if (!state.playing) return@LaunchedEffect
        val playback = Playback(result, state.seated)
        // Time to look around before the chair sets off.
        if (state.seated) delay(SETTLING_IN)
        var last = withFrameNanos { it }
        while (!playback.done) {
            val now = withFrameNanos { it }
            val next = playback.advance((now - last) / 1e9)
            last = now
            val moved = next.position - rehearsal.pose.value.position
            rehearsal.follow(next, moved.dot(next.forward), wrapAngle(next.yaw - rehearsal.pose.value.yaw))
        }
        rehearsal.arrive()
    }

    /** Each wheel listens for a hand of its own, so two hands can push both at once. */
    fun Modifier.rim(rim: Rim) =
        pointerInput(rim) {
            detectSpatialDragGesture(
                context = context,
                targetedToEntity = TargetEntity.any { scene.rim(it) == rim },
                onDragEnd = { rehearsal.release() },
                onDragCancel = { rehearsal.release() },
                onDrag = { e ->
                    val space = content ?: return@detectSpatialDragGesture
                    val by = space.metres(Vector3(e.dragAmount.x, e.dragAmount.y, e.dragAmount.z)) - space.metres(Vector3(0f, 0f, 0f))
                    val rolled = scene.ahead(by, onTheRim = e.interactionKind == InteractionKind.DirectPinch)
                    if (rim == Rim.LEFT) rehearsal.wheel(rolled, 0.0) else rehearsal.wheel(0.0, rolled)
                },
            )
        }

    SpatialView(
        modifier =
            Modifier.fillMaxSize().pointerInput(Unit) {
                var held: Held? = null
                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { scene.grab(it) != null },
                    onDragStart = { _, e -> held = scene.grab(e.targetEntity) },
                    onDragEnd = {
                        if (held is Held.Furniture) rehearsal.settle() else rehearsal.release()
                        held = null
                    },
                    onDragCancel = {
                        if (held is Held.Furniture) rehearsal.settle() else rehearsal.release()
                        held = null
                    },
                    onDrag = { e ->
                        val space = content ?: return@detectSpatialDragGesture
                        val hold = held ?: scene.grab(e.targetEntity)?.also { held = it } ?: return@detectSpatialDragGesture
                        val from = space.metres(Vector3(0f, 0f, 0f))
                        val to = space.metres(Vector3(e.dragAmount.x, e.dragAmount.y, e.dragAmount.z))
                        val drag = scene.overFloor(hold, from, to)
                        when (hold) {
                            is Held.ChairHeld -> rehearsal.push(GRIP, drag)
                            is Held.Furniture -> rehearsal.slide(hold.id, drag)
                        }
                    },
                )
            }.rim(Rim.LEFT).rim(Rim.RIGHT),
        update = { _, _ -> if (state.step == Step.READY) scene.update(state) },
        attachments = {
            // Anchored by its foot, so a longer question grows upward and never covers the model.
            AttachmentPanel(id = DECK, size = deckSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                val now by rehearsal.state.collectAsState()
                PicoTheme { Deck(now, rehearsal, planner::ask, onLeave = { scope.launch { context.openWindowContainer(HOME); closeStage() } }) }
            }
            AttachmentPanel(id = TRAY, size = traySize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                val now by rehearsal.state.collectAsState()
                PicoTheme { Tray(now, rehearsal) { pad.value = it } }
            }
            for (i in 0 until MAX_MARKS) {
                AttachmentPanel(id = "$LABEL$i", size = labelSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                    val now by rehearsal.state.collectAsState()
                    PicoTheme { now.marks().getOrNull(i)?.let { SqueezeLabel(it) } }
                }
            }
        },
        initial = { c, panels ->
            scene.attach(c, panels.entity(DECK), panels.entity(TRAY), (0 until MAX_MARKS).mapNotNull { panels.entity("$LABEL$it") })
            content = c
        },
    )
}

private fun SpatialViewContent.metres(pixels: Vector3) =
    convertPosition(pixels, ViewCoordinateSpace.Local, localSpatialCoordinateSpace)

/** What a hand is holding: the chair or the bed at either size, or a piece of the miniature. */
sealed interface Held {
    val onMiniature: Boolean

    data class ChairHeld(override val onMiniature: Boolean) : Held

    data class Furniture(val id: String, override val onMiniature: Boolean) : Held
}

/** Where the hand holds the chair: the front, so that pulling leads it like a trolley. */
private val GRIP = Vec2(0.0, -0.55)
private const val SETTLING_IN = 1_400L
private const val DECK = "deck"
private const val TRAY = "tray"
private const val LABEL = "mark-"
