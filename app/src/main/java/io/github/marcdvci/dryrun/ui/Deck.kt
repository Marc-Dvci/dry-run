package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.SpatialSoundEffect
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.text.Words
import io.github.marcdvci.dryrun.text.neighbour
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.cm
import io.github.marcdvci.dryrun.state.Page
import io.github.marcdvci.dryrun.state.Rehearsal
import io.github.marcdvci.dryrun.state.RehearsalState
import io.github.marcdvci.dryrun.state.Step

/** The width of the cue card, in dp. At its distance it covers about a third of the view. */
const val CARD_WIDTH = 980

/** Room for the longest question: six trips and a row of buttons. */
const val CARD_HEIGHT = 700

/**
 * The cue card above the miniature. It asks one thing at a time: which chair, which trip, which fix, and
 * finally what to move before the chair arrives.
 */
@Composable
fun Deck(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    Card(CARD_WIDTH.dp, CARD_HEIGHT.dp) {
        when {
            state.step != Step.READY -> Looking(state)
            state.page == Page.CHAIR -> Chairs(state, rehearsal)
            state.page == Page.TRIPS -> Trips(state, rehearsal, onLeave)
            state.page == Page.TRIP -> TripPage(state, rehearsal)
            state.page == Page.FIX -> Fix(state, rehearsal)
            else -> Moves(state, rehearsal)
        }
    }
}

@Composable
private fun ColumnScope.Looking(state: RehearsalState) {
    Overline("The room")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        CircularProgressIndicator(Modifier.size(56.dp))
        Headline("Look around the room")
    }
    Body("Turn slowly and look at the floor, the doors and the furniture.")
    val seen = state.found.filterKeys { it in NAMED }.entries.sortedByDescending { it.value }
    if (seen.isNotEmpty()) Quiet("Seen so far: " + seen.joinToString(", ") { (k, n) -> if (n > 1) "$n ${NAMED.getValue(k)}s" else "1 ${NAMED.getValue(k)}" })
}

private val NAMED =
    linkedMapOf("SOFA" to "sofa", "BED" to "bed", "TABLE" to "table", "CHAIR" to "chair", "CABINET" to "cabinet", "DOOR" to "door", "WINDOW" to "window", "PLANT" to "plant")

@Composable
private fun ColumnScope.Chairs(state: RehearsalState, rehearsal: Rehearsal) {
    Overline(if (state.real) "Your room is ready" else "Sample flat")
    Headline("Which chair is coming home?")
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for (c in Chair.ALL) {
            Tile(c.name + " chair, " + Words.chair(c), { rehearsal.choose(c) }, Modifier.weight(1f).height(360.dp), selected = c.id == state.chair.id) {
                val ink = if (c.id == state.chair.id) Look.Ink else Look.Paper
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Footprint(c, ink)
                    Spacer(Modifier.height(6.dp))
                    Text(c.name, color = ink, fontSize = 31.sp, fontWeight = FontWeight.SemiBold)
                    Text("${cm(c.width)} × ${cm(c.length)} cm", color = ink.copy(alpha = 0.72f), fontSize = 24.sp)
                }
            }
        }
    }
    Quiet(Chair.ALL.first { it.id == state.chair.id }.description + ".")
}

/** The chair seen from above, to scale and pointing left: one glance shows which is widest and which is longest. */
@Composable
private fun Footprint(c: Chair, ink: Color) {
    Canvas(Modifier.size(width = 230.dp, height = 150.dp)) {
        val metre = size.width / 1.25f
        val mid = Offset(size.width / 2 + ((c.length / 2 - c.rearOverhang) * metre).toFloat(), size.height / 2)
        // The chair's frame has its forward along -z: draw z to the right and x downward.
        fun at(x: Double, z: Double) = Offset(mid.x + (z * metre).toFloat(), mid.y + (x * metre).toFloat())
        val outline = c.outline.points
        val path = Path().apply {
            moveTo(at(outline[0].x, outline[0].z).x, at(outline[0].x, outline[0].z).y)
            for (p in outline.drop(1)) at(p.x, p.z).let { lineTo(it.x, it.y) }
            close()
        }
        drawPath(path, ink.copy(alpha = 0.16f))
        drawPath(path, ink, style = Stroke(4f))
        val wheel = (c.wheelRadius * 2 * metre).toFloat()
        val tyre = 0.035f * metre
        for (side in listOf(-1.0, 1.0)) {
            val hub = at(side * (c.width / 2 - 0.02), 0.0)
            drawRoundRect(ink, Offset(hub.x - wheel / 2, hub.y - tyre / 2), Size(wheel, tyre), CornerRadius(tyre / 2, tyre / 2))
        }
    }
}

@Composable
private fun ColumnScope.Trips(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    Overline("${state.chair.name} chair · " + if (state.trips.size == 1) "1 trip of the day" else "${state.trips.size} trips of the day")
    Headline(headline(state))
    val rows = state.trips.indices.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (pair in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (i in pair) TripTile(state, i, rehearsal, Modifier.weight(1f))
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    if (rows.size <= 2) Key()
    val moves = state.moves.size
    Actions {
        Pill("Change chair", rehearsal::back, primary = false)
        if (moves > 0) Pill("Moving list · $moves", rehearsal::showMoves, primary = false)
        Spacer(Modifier.weight(1f))
        Pill("Finish", onLeave, primary = state.results.size == state.trips.size && state.worst == Verdict.CLEAR, sound = SpatialSoundEffect.OpClose)
    }
}

@Composable
private fun TripTile(state: RehearsalState, i: Int, rehearsal: Rehearsal, modifier: Modifier) {
    val trip = state.trips[i]
    val result = state.results.getOrNull(i)
    Tile(trip.name + (result?.let { ", " + Look.word(it.verdict).lowercase() } ?: ""), { rehearsal.select(i) }, modifier.height(100.dp), enabled = result != null, padding = PaddingValues(horizontal = 26.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (result != null) Mark(result.verdict, 40.dp) else CircularProgressIndicator(Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(trip.name, color = Look.Paper, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(result?.let { Look.word(it.verdict) } ?: "Trying…", color = result?.let { Look.of(it.verdict) } ?: Look.Quiet, fontSize = 22.sp)
            }
        }
    }
}

/** What the tape on the floor means. Every verdict has a shape as well as a colour. */
@Composable
private fun Key() {
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
        for (v in Verdict.entries) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Mark(v, 30.dp)
                Quiet(Look.word(v))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 30.dp, height = 8.dp).background(Look.Moved))
            Quiet("Moved")
        }
        Quiet("Tap a trip to watch it.")
    }
}

private fun headline(state: RehearsalState): String {
    if (state.results.size < state.trips.size || state.trips.isEmpty()) return "Trying every trip"
    val stuck = state.results.count { it.verdict == Verdict.STUCK }
    val tight = state.results.count { it.verdict == Verdict.TIGHT }
    val of = state.trips.size
    return when {
        stuck > 0 -> "Stuck on $stuck of $of trips"
        tight > 0 -> if (tight == 1) "1 trip is tight" else "$tight trips are tight"
        else -> "Every trip passes"
    }
}

@Composable
private fun ColumnScope.TripPage(state: RehearsalState, rehearsal: Rehearsal) {
    val i = state.selected ?: return
    val trip = state.trips.getOrNull(i) ?: return
    val result = state.results.getOrNull(i)
    Overline("Trip ${i + 1} of ${state.trips.size} · ${state.chair.name} chair")
    Headline(trip.name)
    state.done?.let { Done(it, state.room) }
    when {
        result == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            CircularProgressIndicator(Modifier.size(44.dp))
            Lead("Driving it again")
        }
        else -> Finding(result, state.chair)
    }
    Quiet(if (state.real) "The full-size chair drives this route across your floor." else "The toy chair drives this route on the model.")
    Actions {
        Pill("All trips", rehearsal::back, primary = false)
        Pill("Watch again", { rehearsal.select(i) }, primary = false, enabled = result?.drive != null)
        Spacer(Modifier.weight(1f))
        if (result != null && result.verdict != Verdict.CLEAR) Pill("Find a fix", rehearsal::askForAdvice)
        else if (state.moves.isNotEmpty()) Pill("Moving list", rehearsal::showMoves)
    }
}

@Composable
private fun Done(change: Change, room: Room?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Kit.TileCorner)).background(Look.Clear.copy(alpha = 0.18f)).padding(horizontal = 26.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Mark(Verdict.CLEAR, 36.dp)
        Body("Done: " + Words.change(change, (change as? Change.Move)?.let { m -> room?.let { neighbour(it, m) } }).replaceFirstChar { it.lowercase() } + ". Added to the moving list.")
    }
}

@Composable
private fun Finding(result: TripResult, chair: Chair) {
    val worst: Squeeze? = result.squeezes.minByOrNull { it.clearance }
    Marked(result.verdict) {
        if (worst == null) {
            Lead("Passes all the way", Look.of(Verdict.CLEAR))
            Body(if (chair.kind == Chair.Kind.SELF_PROPELLED) "With room for the hands on the rims." else "With room to spare on both sides.")
        } else {
            Lead(Look.word(result.verdict) + ": " + Words.between(worst).replaceFirstChar { it.lowercase() }, Look.of(worst.verdict))
            Body(Words.squeeze(worst))
            val more = result.squeezes.size - 1
            if (more > 0) Quiet(if (more == 1) "And one more tight spot on the way." else "And $more more tight spots on the way.")
        }
    }
}

@Composable
private fun ColumnScope.Fix(state: RehearsalState, rehearsal: Rehearsal) {
    val trip = state.selected?.let(state.trips::getOrNull)
    val advice = state.advice
    Overline("A fix" + (trip?.let { " for " + it.name } ?: ""))
    when {
        state.working -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                CircularProgressIndicator(Modifier.size(56.dp))
                Headline("Looking for the smallest change")
            }
            Body("Each piece in the way slides in eight directions, a little further each time, and every trip is driven again.")
            Actions { Pill("Back", rehearsal::back, primary = false) }
        }
        advice == null -> {
            Headline("No single change opens this trip")
            Body("Slide the pink pieces on the model by hand: every trip is driven again when you let go.")
            Actions { Pill("Back", rehearsal::back, primary = false) }
        }
        else -> {
            val toward = (advice.change as? Change.Move)?.let { state.room?.let { r -> neighbour(r, it) } }
            Headline(Words.change(advice.change, toward), Look.Moved)
            Marked(advice.after.verdict) {
                Lead("Then ${advice.trip.name} " + if (advice.after.verdict == Verdict.CLEAR) "passes" else "passes, but only just", Look.of(advice.after.verdict))
                if (advice.change is Change.Move) Body("No other trip gets worse.")
            }
            Actions {
                Pill("Back", rehearsal::back, primary = false)
                Spacer(Modifier.weight(1f))
                Pill("Try it", rehearsal::takeAdvice, sound = SpatialSoundEffect.StateSuccess)
            }
        }
    }
}

@Composable
private fun ColumnScope.Moves(state: RehearsalState, rehearsal: Rehearsal) {
    val moves = state.moves
    Overline("Moving list · ${state.chair.name} chair")
    Headline("Before the chair arrives")
    if (moves.isEmpty()) Body("Nothing to move yet. Find a fix for a trip, or slide a pink piece on the model.")
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        moves.forEachIndexed { n, change ->
            val toward = (change as? Change.Move)?.let { m -> state.room?.let { neighbour(it, m) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Look.Moved), contentAlignment = Alignment.Center) {
                    Text("${n + 1}", color = Look.Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                }
                Lead(Words.change(change, toward))
            }
        }
    }
    if (moves.isNotEmpty() && state.results.size == state.trips.size) {
        val passing = state.results.count { it.verdict != Verdict.STUCK }
        val of = state.trips.size
        Marked(if (passing == of) Verdict.CLEAR else Verdict.STUCK) {
            Body(
                when (passing) {
                    of -> "Then every trip passes."
                    1 -> "Then 1 of $of trips passes. The others still need a fix."
                    else -> "Then $passing of $of trips pass. The others still need a fix."
                }
            )
        }
    }
    Actions {
        if (moves.isNotEmpty()) Pill("Put everything back", rehearsal::putBack, primary = false)
        Spacer(Modifier.weight(1f))
        Pill("Back to the trips", rehearsal::back)
    }
}

/** The sign that stands on a tight spot of the real floor. */
@Composable
fun SqueezeLabel(s: Squeeze) {
    Row(
        Modifier.clip(RoundedCornerShape(32.dp)).background(Kit.Ground).padding(horizontal = 32.dp, vertical = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Mark(s.verdict, 46.dp)
        Spacer(Modifier.width(22.dp))
        Column {
            Text(Words.between(s), color = Look.Paper, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            Text(Words.squeeze(s), color = Look.Quiet, fontSize = 26.sp)
        }
    }
}
