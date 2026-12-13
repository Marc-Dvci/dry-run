package io.github.marcdvci.dryrun.scene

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
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.platform.containers.closeStage
import com.pico.spatial.ui.platform.containers.openWindowContainer
import io.github.marcdvci.dryrun.BuildConfig
import io.github.marcdvci.dryrun.DryRunApplication
import io.github.marcdvci.dryrun.day.PlannerClient
import io.github.marcdvci.dryrun.HOME
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.SampleFlat
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.wrapAngle
import io.github.marcdvci.dryrun.sense.RoomScanner
import io.github.marcdvci.dryrun.state.MAX_MARKS
import io.github.marcdvci.dryrun.state.Step
import io.github.marcdvci.dryrun.state.marks
import io.github.marcdvci.dryrun.ui.CARD_HEIGHT
import io.github.marcdvci.dryrun.ui.CARD_WIDTH
import io.github.marcdvci.dryrun.ui.Deck
import io.github.marcdvci.dryrun.ui.SqueezeLabel
import kotlinx.coroutines.Dispatchers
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

    // A knock each time the chair meets something new, and the rolling sound kept in step with its speed.
    val touching = state.touching.map { it.obstacle.id }.toSet()
    var touched by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(touching) {
        if ((touching - touched).isNotEmpty()) scene.knock()
        touched = touching
    }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            scene.tick((now - last) / 1e9)
            last = now
        }
    }

    // Plays the selected trip at an easy walking pace, slower where it is tight.
    LaunchedEffect(state.selected, state.playing) {
        val poses = state.result?.drive?.poses ?: return@LaunchedEffect
        if (!state.playing) return@LaunchedEffect
        val tight = state.result?.squeezes.orEmpty().map { it.pose.position }
        var at = 0.0
        var last = withFrameNanos { it }
        while (at < poses.size - 1) {
            val now = withFrameNanos { it }
            val here = poses[at.toInt()]
            val slow = if (tight.any { it.distanceTo(here.position) < 0.5 }) 0.45 else 1.0
            at = (at + (now - last) / 1e9 * POSES_PER_SECOND * slow).coerceAtMost(poses.size - 1.0)
            last = now
            val i = at.toInt().coerceAtMost(poses.size - 2)
            val (a, b) = poses[i] to poses[i + 1]
            val t = at - i
            val turn = wrapAngle(b.yaw - a.yaw)
            val next = Pose(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t, wrapAngle(a.yaw + turn * t))
            val moved = next.position - rehearsal.pose.value.position
            rehearsal.follow(next, moved.dot(next.forward), wrapAngle(next.yaw - rehearsal.pose.value.yaw))
        }
        rehearsal.play(false)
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
                        rehearsal.release()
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
            },
        update = { _, _ -> if (state.step == Step.READY) scene.update(state) },
        attachments = {
            // Anchored by its foot, so a longer question grows upward and never covers the model.
            AttachmentPanel(id = DECK, size = deckSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                val now by rehearsal.state.collectAsState()
                PicoTheme { Deck(now, rehearsal, planner::ask, onLeave = { scope.launch { context.openWindowContainer(HOME); closeStage() } }) }
            }
            for (i in 0 until MAX_MARKS) {
                AttachmentPanel(id = "$LABEL$i", size = labelSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                    val now by rehearsal.state.collectAsState()
                    PicoTheme { now.marks().getOrNull(i)?.let { SqueezeLabel(it) } }
                }
            }
        },
        initial = { c, panels ->
            scene.attach(c, panels.entity(DECK), (0 until MAX_MARKS).mapNotNull { panels.entity("$LABEL$it") })
            content = c
        },
    )
}

private fun SpatialViewContent.metres(pixels: Vector3) =
    convertPosition(pixels, ViewCoordinateSpace.Local, localSpatialCoordinateSpace)

/** What a hand is holding: the chair at either size, or a piece of the miniature. */
sealed interface Held {
    val onMiniature: Boolean

    data class ChairHeld(override val onMiniature: Boolean) : Held

    data class Furniture(val id: String) : Held {
        override val onMiniature = true
    }
}

/** Where the hand holds the chair: the front, so that pulling leads it like a trolley. */
private val GRIP = Vec2(0.0, -0.55)
private const val POSES_PER_SECOND = 24.0
private const val DECK = "deck"
private const val LABEL = "mark-"
