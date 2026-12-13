package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.state.Rehearsal
import io.github.marcdvci.dryrun.state.RehearsalState
import io.github.marcdvci.dryrun.state.Step

/** The panel beside the miniature: the trips of the day, what each found, and what to change. */
@Composable
fun Deck(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    Column(
        Modifier.width(560.dp).clip(RoundedCornerShape(36.dp)).background(Look.InkSoft).padding(30.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (state.step != Step.READY) Looking(state) else Trips(state, rehearsal, onLeave)
    }
}

@Composable
private fun Looking(state: RehearsalState) {
    Title("Looking at the room")
    Quiet("Turn slowly and look at the floor and the furniture.")
    val seen = state.found.filterKeys { it in NAMED }.entries.sortedByDescending { it.value }
    if (seen.isNotEmpty()) Body(seen.joinToString("  ·  ") { (k, n) -> if (n > 1) "$n ${NAMED.getValue(k)}s" else NAMED.getValue(k) })
}

private val NAMED =
    linkedMapOf("SOFA" to "sofa", "BED" to "bed", "TABLE" to "table", "CHAIR" to "chair", "CABINET" to "cabinet", "DOOR" to "door", "WINDOW" to "window", "PLANT" to "plant")

@Composable
private fun Trips(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Title(headline(state))
            Quiet(state.chair.name + " chair, " + Words.chair(state.chair))
        }
    }
    Chairs(state.chair, rehearsal::choose)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.trips.forEachIndexed { i, trip -> TripRow(trip.name, state.results.getOrNull(i), state.selected == i) { rehearsal.select(if (state.selected == i) null else i) } }
    }
    state.result?.let { Finding(it) }
    if (state.advice != null || state.adviceWanted) AdviceCard(state, rehearsal)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.advice == null && !state.adviceWanted && state.results.any { it.verdict != Verdict.CLEAR }) {
            Button(onClick = rehearsal::askForAdvice) { Text("What should I move?") }
        }
        if (state.moved.isNotEmpty() || state.removed.isNotEmpty()) Button(onClick = rehearsal::putBack) { Text("Put everything back") }
        Button(onClick = onLeave) { Text("Finish") }
    }
}

private fun headline(state: RehearsalState): String {
    if (state.working && state.results.size < state.trips.size) return "Trying every trip"
    val stuck = state.results.count { it.verdict == Verdict.STUCK }
    val tight = state.results.count { it.verdict == Verdict.TIGHT }
    return when {
        state.results.isEmpty() -> "Push the toy chair"
        stuck > 0 -> if (stuck == 1) "Stuck on 1 trip" else "Stuck on $stuck trips"
        tight > 0 -> if (tight == 1) "1 trip is tight" else "$tight trips are tight"
        else -> "This chair fits"
    }
}

@Composable
private fun Chairs(current: Chair, choose: (Chair) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in Chair.ALL) {
            val on = c.id == current.id
            Box(
                Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Look.Paper else Color(0x22F4F7F8)).semantics(mergeDescendants = true) { contentDescription = c.name + " chair" }.clickable(role = Role.Button) { choose(c) }.padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(c.name, color = if (on) Look.Ink else Look.Paper, fontSize = 19.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun TripRow(name: String, result: TripResult?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (selected) Color(0x33F4F7F8) else Color.Transparent).semantics(mergeDescendants = true) { contentDescription = name + (result?.let { ", " + Look.word(it.verdict).lowercase() } ?: "") }.clickable(enabled = result != null, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (result != null) Mark(result.verdict) else Box(Modifier.size(26.dp))
        Spacer(Modifier.width(16.dp))
        Text(name, color = Look.Paper, fontSize = 22.sp, modifier = Modifier.weight(1f))
        if (result != null) Text(Look.word(result.verdict), color = Look.Quiet, fontSize = 19.sp)
    }
}

@Composable
private fun Finding(result: TripResult) {
    val worst: Squeeze = result.squeezes.minByOrNull { it.clearance } ?: return
    Column {
        Text(Words.between(worst), color = Look.of(worst.verdict), fontSize = 21.sp, fontWeight = FontWeight.Medium)
        Body(Words.squeeze(worst))
    }
}

@Composable
private fun AdviceCard(state: RehearsalState, rehearsal: Rehearsal) {
    val advice = state.advice
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            state.working -> Body("Trying every way to slide the furniture…")
            advice == null -> Body("No single change opens this trip. Slide a few things yourself: the pink ones move.")
            else -> {
                val toward = (advice.change as? Change.Move)?.let { state.room?.let { r -> neighbour(r, it) } }
                Text(Words.change(advice.change, toward), color = Look.Moved, fontSize = 23.sp, fontWeight = FontWeight.Medium)
                Body("${advice.trip.name}: ${Look.word(advice.after.verdict).lowercase()}.")
                Button(onClick = rehearsal::takeAdvice) { Text("Try it") }
            }
        }
    }
}

@Composable private fun Title(text: String) = Text(text, color = Look.Paper, fontSize = 33.sp, fontWeight = FontWeight.SemiBold)

@Composable private fun Body(text: String) = Text(text, color = Look.Paper, fontSize = 21.sp, lineHeight = 28.sp)

@Composable private fun Quiet(text: String) = Text(text, color = Look.Quiet, fontSize = 19.sp, lineHeight = 26.sp)

/** The sign that stands on a tight spot of the real floor. */
@Composable
fun SqueezeLabel(s: Squeeze) {
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).background(Look.InkSoft).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Mark(s.verdict, 34.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(Words.between(s), color = Look.Paper, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            Text(Words.squeeze(s), color = Look.Quiet, fontSize = 20.sp)
        }
    }
}
