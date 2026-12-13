package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.platform.SpatialSoundEffect
import io.github.marcdvci.dryrun.R
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.text.Words
import io.github.marcdvci.dryrun.text.neighbour
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.cm
import io.github.marcdvci.dryrun.state.Heard
import io.github.marcdvci.dryrun.state.Page
import io.github.marcdvci.dryrun.state.Planner
import io.github.marcdvci.dryrun.state.Rehearsal
import io.github.marcdvci.dryrun.state.RehearsalState
import io.github.marcdvci.dryrun.state.Step

/** The width of the cue card, in dp. At its distance it covers about a third of the view. */
const val CARD_WIDTH = 980

/** Room for the longest question: five trips, the tile to describe a day, and a row of buttons. */
const val CARD_HEIGHT = 700

/**
 * The cue card above the miniature. It asks one thing at a time: which chair, which trip, which fix, and
 * finally what to move before the chair arrives.
 */
@Composable
fun Deck(state: RehearsalState, rehearsal: Rehearsal, planner: Planner, onLeave: () -> Unit) {
    Card(CARD_WIDTH.dp, CARD_HEIGHT.dp) {
        when {
            state.step != Step.READY -> Looking(state)
            state.page == Page.CHAIR -> Chairs(state, rehearsal)
            state.page == Page.TRIPS -> Trips(state, rehearsal, onLeave)
            state.page == Page.TRIP -> TripPage(state, rehearsal)
            state.page == Page.FIX -> Fix(state, rehearsal)
            state.page == Page.DAY -> Day(state, rehearsal, planner)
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(
                        painterResource(PICTURES.getValue(c.id)),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().height(200.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Text(c.name, color = ink, fontSize = 31.sp, fontWeight = FontWeight.SemiBold)
                    Text("${cm(c.width)} × ${cm(c.length)} cm", color = ink.copy(alpha = 0.72f), fontSize = 24.sp)
                }
            }
        }
    }
    Quiet(Chair.ALL.first { it.id == state.chair.id }.description + ".")
}

/** Each chair rendered from the model the rehearsal uses, all from the same camera, so their sizes compare. */
private val PICTURES = mapOf("standard" to R.drawable.chair_standard, "transit" to R.drawable.chair_transit, "powered" to R.drawable.chair_powered)

@Composable
private fun ColumnScope.Trips(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    val count = if (state.trips.size == 1) "1 trip" else "${state.trips.size} trips"
    Overline("${state.chair.name} chair · " +
            when {
                state.heard == Heard.BY_NAME -> "$count, matched by name on the headset"
                state.ownDay -> "$count from your words"
                else -> "$count of an ordinary day"
            })
    Headline(headline(state))
    // The trips, then one more tile: the way to describe a day of one's own.
    val rows = (state.trips.indices + OWN_DAY).chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (pair in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (i in pair) if (i == OWN_DAY) OwnDayTile(state, rehearsal, Modifier.weight(1f)) else TripTile(state, i, rehearsal, Modifier.weight(1f))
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
                Text(
                    (result?.let { Look.word(it.verdict) } ?: "Trying…") + (trip.note?.let { " · $it" } ?: ""),
                    color = result?.let { Look.of(it.verdict) } ?: Look.Quiet,
                    fontSize = 22.sp,
                    maxLines = 1,
                )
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

private const val OWN_DAY = -1

@Composable
private fun OwnDayTile(state: RehearsalState, rehearsal: Rehearsal, modifier: Modifier) {
    val title = if (state.ownDay) "Change your day" else "Describe your day"
    Tile(title, rehearsal::describeDay, modifier.height(100.dp), accent = Look.Spike.copy(alpha = 0.6f), padding = PaddingValues(horizontal = 26.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("+", color = Look.Spike, fontSize = 44.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f)) {
                Text(title, color = Look.Paper, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("Your own trips, in your words", color = Look.Quiet, fontSize = 22.sp, maxLines = 1)
            }
        }
    }
}

/**
 * A day in the person's own words. They can type, or tap sentences built from the places this room has; the
 * planner turns the words into trips between those places, and the engine drives them.
 */
@Composable
private fun ColumnScope.Day(state: RehearsalState, rehearsal: Rehearsal, planner: Planner) {
    Overline("Your day · in your own words")
    Headline("Describe a day in the chair")
    TextField(
        value = state.words,
        onValueChange = rehearsal::write,
        modifier = Modifier.fillMaxWidth().height(150.dp),
        textStyle = TextStyle(color = Look.Paper, fontSize = 26.sp, lineHeight = 34.sp),
        placeholder = { Text("For example: up for the toilet at night, a nap on the sofa after lunch", color = Look.Quiet, fontSize = 26.sp, lineHeight = 34.sp) },
        enabled = !state.planning,
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (pair in suggestions(state).chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (line in pair) {
                    Tile(line, { rehearsal.add(line) }, padding = PaddingValues(horizontal = 24.dp, vertical = 14.dp), enabled = !state.planning) {
                        Text("+ $line", color = Look.Paper, fontSize = 23.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    when {
        state.planning ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CircularProgressIndicator(Modifier.size(36.dp))
                Body("Reading your day…")
            }
        state.heard == Heard.NO_PLACE -> Body("No place in this room came up. Use the names on the model: " + state.places.take(4).joinToString(", ") { it.name.lowercase() } + ".", Look.Tight)
        state.heard == Heard.UNREACHABLE -> Body("The planner can't be reached. Name a place on the model, such as " + state.places.take(3).joinToString(", ") { it.name.lowercase() } + ".", Look.Tight)
    }
    Actions {
        Pill("Back", rehearsal::back, primary = false)
        if (state.ownDay) Pill("Usual trips", rehearsal::usualDay, primary = false)
        Spacer(Modifier.weight(1f))
        Pill("Plan these trips", { rehearsal.planDay(planner) }, enabled = state.words.isNotBlank() && !state.planning)
    }
}

/** Sentences to tap, made from what this room has, so a day can be told without a keyboard. */
private fun suggestions(state: RehearsalState): List<String> {
    val names = state.places.map { it.name.lowercase() }
    fun has(vararg words: String) = names.firstOrNull { n -> words.any { it in n } }
    return listOfNotNull(
        has("toilet")?.let { "Up at night for the toilet." },
        has("table", "desk")?.let { "Breakfast at the $it." },
        has("sofa", "armchair")?.let { "A nap on the $it after lunch." },
        has("window")?.let { "Reading by the $it." },
        has("door")?.let { "Home through the $it." },
    ).take(4)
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
    Overline("Trip ${i + 1} of ${state.trips.size} · " + (trip.note ?: "${state.chair.name} chair"))
    Headline(trip.name)
    state.done?.let { Done(it, state.room) }
    when {
        result == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            CircularProgressIndicator(Modifier.size(44.dp))
            Lead("Driving it again")
        }
        else -> Finding(result, state.chair)
    }
    if (result?.drive != null) {
        Tile("Sit in the chair and ride this trip", rehearsal::sit, Modifier.fillMaxWidth(), accent = Look.Spike.copy(alpha = 0.6f), padding = PaddingValues(horizontal = 28.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                Image(painterResource(PICTURES.getValue(state.chair.id)), contentDescription = null, modifier = Modifier.size(84.dp), contentScale = ContentScale.Fit)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Sit in the chair", color = Look.Paper, fontSize = 29.sp, fontWeight = FontWeight.SemiBold)
                    Text("Ride this trip at full size, from seated eye height", color = Look.Quiet, fontSize = 23.sp)
                }
            }
        }
    }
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
            Body("Slide furniture on the model by hand: every trip is driven again when you let go.")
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
    if (moves.isEmpty()) Body("Nothing to move yet. Find a fix for a trip, or slide furniture on the model by hand.")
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

const val TRAY_WIDTH = 720
const val TRAY_HEIGHT = 270

/** The tray in front of the person in the chair: where the trip goes, what stopped it, and the way out. */
@Composable
fun Tray(state: RehearsalState, rehearsal: Rehearsal) {
    val result = state.result ?: return
    val halted = !state.playing && state.touching.isNotEmpty()
    // Of all the spots that are too narrow, the one the chair is now pressed against.
    val here = result.squeezes.filter { it.verdict == Verdict.STUCK }.maxByOrNull { s -> s.between.count { b -> state.touching.any { it.obstacle.id == b.id } } }
    Column(
        Modifier.size(TRAY_WIDTH.dp, TRAY_HEIGHT.dp).clip(RoundedCornerShape(Kit.Corner)).background(Kit.Ground).padding(horizontal = 38.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Overline(result.trip.name)
        when {
            state.playing -> Lead("On the way")
            halted -> {
                Lead(here?.let { "Stuck " + Words.between(it).replaceFirstChar { c -> c.lowercase() } } ?: "Stuck here", Look.Stuck)
                here?.let { Quiet(Words.squeeze(it)) }
            }
            else -> Lead("Arrived", Look.of(result.verdict))
        }
        Actions {
            Pill("Again", rehearsal::sit, primary = false)
            Spacer(Modifier.weight(1f))
            Pill("Get out of the chair", rehearsal::stand)
        }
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
