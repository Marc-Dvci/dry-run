package io.github.marcdvci.dryrun.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.SpatialSoundEffect
import io.github.marcdvci.dryrun.R
import io.github.marcdvci.dryrun.core.CareBed
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.text.Words
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Vec2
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
            state.page == Page.SIZE -> Size(state, rehearsal)
            state.page == Page.BED -> Bed(state, rehearsal)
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
        for (model in Chair.ALL) {
            val current = model.id == state.chair.id
            // The one chosen last may have been given a size of its own.
            val c = if (current) state.chair else model
            Tile(c.name + " chair, " + Words.chair(c), { rehearsal.choose(c) }, Modifier.weight(1f).height(330.dp), selected = current) {
                val ink = if (current) Look.Ink else Look.Paper
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Picture(PICTURES.getValue(c.id), 180)
                    Text(c.name, color = ink, fontSize = 31.sp, fontWeight = FontWeight.SemiBold)
                    Text("${cm(c.width)} × ${cm(c.length)} cm", color = ink.copy(alpha = 0.72f), fontSize = 24.sp)
                }
            }
        }
    }
    Actions {
        Box(Modifier.weight(1f)) { Quiet(state.chair.description + ".") }
        Pill("Another size", rehearsal::askSize, primary = false)
    }
}

@Composable
private fun Picture(picture: Int, height: Int) =
    Image(painterResource(picture), contentDescription = null, modifier = Modifier.fillMaxWidth().height(height.dp), contentScale = ContentScale.Fit)

/** The size of a chair that is not one of the three, a centimetre at a time. */
@Composable
private fun ColumnScope.Size(state: RehearsalState, rehearsal: Rehearsal) {
    val chair = state.sizing ?: return
    Overline("${chair.name} chair")
    Headline("What size is yours?")
    Stepper("Width", "At the widest point, over the wheels", cm(chair.width), { rehearsal.resize(wider = -0.01) }, { rehearsal.resize(wider = 0.01) })
    Stepper("Length", "From the back wheels to the footrests", cm(chair.length), { rehearsal.resize(longer = -0.01) }, { rehearsal.resize(longer = 0.01) })
    Actions {
        Pill("Back", rehearsal::back, primary = false)
        Spacer(Modifier.weight(1f))
        Pill("Use this size", rehearsal::keepSize)
    }
}

@Composable
private fun Stepper(name: String, how: String, value: Int, less: () -> Unit, more: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Kit.TileCorner)).background(Kit.Raised).padding(horizontal = 30.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Lead(name)
            Quiet(how)
        }
        Round("−", "$name, one centimetre less", less)
        Text("$value cm", Modifier.width(150.dp), color = Look.Paper, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Round("+", "$name, one centimetre more", more)
    }
}

@Composable
private fun Round(sign: String, label: String, onClick: () -> Unit) =
    Tile(label, onClick, Modifier.size(88.dp), padding = PaddingValues(0.dp)) {
        Text(sign, Modifier.align(Alignment.Center), color = Look.Paper, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
    }

/** Asked only in a room where the scan found no bed: the chair rarely comes home alone. */
@Composable
private fun ColumnScope.Bed(state: RehearsalState, rehearsal: Rehearsal) {
    Overline("${state.chair.name} chair · " + if (state.bed == null) "no bed in this room" else "hospital bed")
    when {
        state.placing -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                CircularProgressIndicator(Modifier.size(56.dp))
                Headline("Finding a place for the bed")
            }
            Body("Along every wall, until each trip of the day still passes.")
        }
        state.bed != null -> {
            Headline("Is this the place for the bed?")
            Body("Slide it on the model, or take hold of it in the room. Every trip is driven again when you let go.")
            Trips(state)
            Actions {
                Pill("Take it out", rehearsal::noBed, primary = false)
                Pill("Turn it", rehearsal::turnBed, primary = false)
                Spacer(Modifier.weight(1f))
                Pill("It stays here", { rehearsal.showTrips() })
            }
        }
        else -> {
            Headline("Does a bed have to go here too?")
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Tile("A hospital bed. " + BED_SIZE, rehearsal::bringBed, Modifier.weight(1f).height(330.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Picture(R.drawable.bed, 180)
                        Text("A hospital bed", color = Look.Paper, fontSize = 31.sp, fontWeight = FontWeight.SemiBold)
                        Text(BED_SIZE, color = Look.Quiet, fontSize = 24.sp)
                    }
                }
                Tile("Only the chair. " + Words.chair(state.chair), rehearsal::noBed, Modifier.weight(1f).height(330.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Picture(PICTURES.getValue(state.chair.id), 180)
                        Text("Only the chair", color = Look.Paper, fontSize = 31.sp, fontWeight = FontWeight.SemiBold)
                        Text("${cm(state.chair.width)} × ${cm(state.chair.length)} cm", color = Look.Quiet, fontSize = 24.sp)
                    }
                }
            }
            if (state.noRoomForBed) Body("No stretch of wall in this room is long enough for a hospital bed.", Look.Tight)
            else Actions { Pill("Back", rehearsal::back, primary = false) }
        }
    }
}

private val BED_SIZE = "${cm(CareBed.WIDTH)} × ${cm(CareBed.LENGTH)} cm"

/** How the day goes with the bed where it stands, in one line. */
@Composable
private fun Trips(state: RehearsalState) {
    val done = !state.working && state.results.isNotEmpty()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        if (done) Mark(state.worst ?: Verdict.CLEAR, 44.dp) else CircularProgressIndicator(Modifier.size(44.dp))
        Lead(headline(state), if (done) Look.of(state.worst ?: Verdict.CLEAR) else Look.Paper)
    }
    val stuck = state.results.filter { it.verdict != Verdict.CLEAR }
    if (done && stuck.isNotEmpty()) Quiet(stuck.joinToString(", ") { it.trip.name })
}

/** Each chair rendered from the model the rehearsal uses, all from the same camera, so their sizes compare. */
private val PICTURES = mapOf("standard" to R.drawable.chair_standard, "transit" to R.drawable.chair_transit, "powered" to R.drawable.chair_powered)

@Composable
private fun ColumnScope.Trips(state: RehearsalState, rehearsal: Rehearsal, onLeave: () -> Unit) {
    val count = if (state.trips.size == 1) "1 trip" else "${state.trips.size} trips"
    Overline("${state.chair.name} · " +
            when {
                state.heard == Heard.BY_NAME -> "$count, matched by name on the headset"
                state.ownDay -> "$count from your words"
                else -> "$count of an ordinary day"
            } + when (state.stays.size) {
                0 -> ""
                1 -> " · the ${state.stays.first()} stays"
                else -> " · ${state.stays.size} pieces stay"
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
    if (rows.size <= 2) Key() else Quiet("Tap a trip to watch it. Slide furniture on the model to try another layout.")
    val moves = state.moves.size
    Actions {
        if (state.bed == null) Pill("Change chair", rehearsal::back, primary = false, narrow = moves > 0)
        else {
            Pill("Chair", rehearsal::back, primary = false, narrow = true)
            Pill("Bed", rehearsal::showBed, primary = false, narrow = true)
        }
        if (moves > 0) Pill("Moving list · $moves", rehearsal::showMoves, primary = false, narrow = true)
        Spacer(Modifier.weight(1f))
        Pill("Finish", onLeave, primary = state.results.size == state.trips.size && state.worst == Verdict.CLEAR, sound = SpatialSoundEffect.OpClose)
    }
}

@Composable
private fun TripTile(state: RehearsalState, i: Int, rehearsal: Rehearsal, modifier: Modifier) {
    val trip = state.trips[i]
    val result = state.results.getOrNull(i)
    Tile(trip.name + (result?.let { ", " + Look.word(it.verdict).lowercase() } ?: ""), { rehearsal.select(i) }, modifier.height(96.dp), enabled = result != null, padding = PaddingValues(horizontal = 26.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (result != null) Mark(result.verdict, 40.dp) else CircularProgressIndicator(Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(trip.name, color = Look.Paper, fontSize = nameSize(trip.name), fontWeight = FontWeight.SemiBold, maxLines = 1)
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

/** A tile holds 22 characters at full size; a longer name, such as "Hospital bed to High table", gets smaller type instead of losing its end. */
private fun nameSize(name: String) = if (name.length <= 22) 28.sp else (28f * 22 / name.length).coerceAtLeast(19f).sp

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
    Tile(title, rehearsal::describeDay, modifier.height(96.dp), accent = Look.Spike.copy(alpha = 0.6f), padding = PaddingValues(horizontal = 26.dp, vertical = 12.dp)) {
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
        // The field has colours of its own and lets them win over the style: dark text, unless told otherwise.
        colors = TextFieldDefaults.textFieldColors(textColor = Look.Paper, backgroundColor = Kit.Raised, focusedColor = Kit.Line, placeholderColor = Look.Quiet),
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
    fun has(vararg words: String) = words.firstNotNullOfOrNull { w -> names.firstOrNull { w in it } }
    val seat = has("sofa", "armchair")
    return listOfNotNull(
        has("toilet")?.let { "Up at night for the toilet." },
        has("table", "desk")?.let { "Breakfast at the $it." },
        seat?.let { "A nap on the $it after lunch." },
        seat?.takeIf { it in state.loose }?.let { "The $it can't be moved." },
        has("window")?.let { "Reading by the $it." },
        has("door")?.let { if (it.last().isDigit()) "Home through $it." else "Home through the $it." },
    ).take(4)
}

private fun headline(state: RehearsalState): String {
    if (state.results.size < state.trips.size || state.trips.isEmpty()) return "Trying every trip"
    val stuck = state.results.count { it.verdict == Verdict.STUCK }
    val tight = state.results.count { it.verdict == Verdict.TIGHT }
    val of = state.trips.size
    return when {
        stuck > 0 -> if (of == 1) "This trip gets stuck" else "Stuck on $stuck of $of trips"
        tight > 0 -> if (of == 1) "This trip is tight" else if (tight == 1) "1 trip is tight" else "$tight trips are tight"
        else -> if (of == 1) "This trip passes" else "Every trip passes"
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
        else -> {
            Finding(result, state.chair)
            result.squeezes.minByOrNull { it.clearance }?.takeIf { it.opening != null }?.let { Gap(it, state.chair) }
        }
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
        else if (result != null && i + 1 in state.results.indices) Pill("Next trip", { rehearsal.select(i + 1) })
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
        Body("Done: " + said(change, room).replaceFirstChar { it.lowercase() } + ". Added to the moving list.")
    }
}

private fun said(change: Change, room: Room?) = if (room == null) Words.change(change, toward = null) else Words.change(change, room)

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

/**
 * The opening and the chair that has to go through it, to one scale: what stands on each side, the chair, and the room
 * for a hand on each rim. What does not fit lies over the sides, in red.
 */
@Composable
private fun Gap(s: Squeeze, chair: Chair) {
    val opening = s.opening ?: return
    val hand = (s.needed - chair.width) / 2
    val scale = (CARD_WIDTH - 2 * 48) / (s.needed + GAP_SIDES)
    val side = ((s.needed + GAP_SIDES - opening) / 2 * scale).dp
    val names = if (s.between.size == 2) s.between.map { it.name } else List(2) { s.between.firstOrNull()?.name ?: "" }
    val told = "The opening is ${cm(opening)} cm wide. The chair is ${cm(chair.width)} cm, with ${cm(hand)} cm on each side for " + if (chair.kind == Chair.Kind.SELF_PROPELLED) "the hands." else "safety."
    Box(Modifier.fillMaxWidth().height(96.dp).clearAndSetSemantics { contentDescription = told }) {
        Row(Modifier.fillMaxWidth()) {
            for (i in 0..1) {
                if (i == 1) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${cm(opening)} cm", color = Look.of(s.verdict), fontSize = 24.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(Modifier.width(side).height(96.dp).clip(RoundedCornerShape(14.dp)).background(Kit.Line), contentAlignment = Alignment.TopCenter) {
                    Text(names[i], Modifier.padding(top = 3.dp), color = Look.Quiet, fontSize = 21.sp, lineHeight = 24.sp, maxLines = 1)
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Hand(hand, scale)
            Box(Modifier.width((chair.width * scale).dp).height(52.dp), contentAlignment = Alignment.Center) {
                val over = (chair.width - opening) / 2 * scale
                Canvas(Modifier.size((chair.width * scale).dp, 52.dp)) {
                    drawRect(Look.Paper)
                    if (over > 0) for (x in listOf(0f, size.width - over.dp.toPx())) drawRect(Look.Stuck, Offset(x, 0f), androidx.compose.ui.geometry.Size(over.dp.toPx(), size.height))
                }
                Text("Chair, ${cm(chair.width)} cm", color = Look.Ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Hand(hand, scale)
        }
    }
}

/** The room for a hand beside the chair. */
@Composable
private fun Hand(wide: Double, scale: Double) =
    Canvas(Modifier.size((wide * scale).dp, 52.dp)) {
        drawRect(Look.Spike.copy(alpha = 0.35f))
        drawRect(Look.Spike, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
    }

/** What is drawn of the things on both sides, in metres. */
private const val GAP_SIDES = 0.30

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
            Headline(said(advice.change, state.room), Look.Moved)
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Look.Moved), contentAlignment = Alignment.Center) {
                    Text("${n + 1}", color = Look.Ink, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                }
                Lead(said(change, state.room))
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

const val TRAY_WIDTH = 760
const val TRAY_HEIGHT = 290

/**
 * The tray in front of the person in the chair: where the trip goes, what stopped it, the way out, and a pad to drive
 * the chair oneself. [onPad] is told how far the pad is pushed, ahead and to the right.
 */
@Composable
fun Tray(state: RehearsalState, rehearsal: Rehearsal, onPad: (Vec2) -> Unit) {
    val result = state.result ?: return
    val halted = !state.playing && !state.byHand && state.touching.isNotEmpty()
    // Of all the spots that are too narrow, the one the chair is now pressed against.
    val here = result.squeezes.filter { it.verdict == Verdict.STUCK }.maxByOrNull { s -> s.between.count { b -> state.touching.any { it.obstacle.id == b.id } } }
    Row(
        Modifier.size(TRAY_WIDTH.dp, TRAY_HEIGHT.dp).clip(RoundedCornerShape(Kit.Corner)).background(Kit.Ground).padding(start = 38.dp, top = 26.dp, bottom = 26.dp, end = 26.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Overline(if (state.byHand) "You are driving" else result.trip.name)
            when {
                state.byHand -> ByHand(state)
                state.playing -> {
                    Lead("On the way")
                    Quiet("Push the pad to take over.")
                }
                halted -> {
                    Lead(here?.let { Words.between(it) } ?: "Stuck here", Look.Stuck)
                    here?.let { Quiet(Words.squeeze(it)) }
                }
                else -> Lead("Arrived", Look.of(result.verdict))
            }
            Actions {
                Pill("Again", rehearsal::sit, primary = false, narrow = true)
                Pill("Get out", rehearsal::stand, narrow = true)
            }
        }
        DrivePad(onPad)
    }
}

@Composable
private fun ByHand(state: RehearsalState) {
    val caught = state.caught?.takeIf { it.opening != null && it.verdict != Verdict.CLEAR }
    val touched = state.touching.firstOrNull()?.obstacle
    when {
        caught != null && touched != null -> {
            Lead(Words.between(caught), Look.of(caught.verdict))
            Quiet(Words.squeeze(caught))
        }
        touched != null -> {
            Lead("Touching the ${touched.name}", Look.Stuck)
            Quiet("Back off, or turn away from it.")
        }
        else -> {
            Lead("Free to roll")
            Quiet("Pad or wheels: push ahead to roll.")
        }
    }
}

/** A round pad under one finger or one pinch: push ahead to roll, aside to turn, let go to stop. */
@Composable
private fun DrivePad(onPad: (Vec2) -> Unit) {
    var push by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) { onDispose { onPad(Vec2.ZERO) } }
    Canvas(
        Modifier.size(PAD.dp)
            .clip(CircleShape)
            .spatialHoverEffect()
            .semantics { contentDescription = "Drive pad. Push ahead to roll, aside to turn." }
            .pointerInput(Unit) {
                val reach = size.width * 0.32f
                fun tell(to: Offset) {
                    push = to.getDistance().let { if (it > reach) to * (reach / it) else to }
                    onPad(Vec2((push.x / reach).toDouble(), (-push.y / reach).toDouble()))
                }
                detectDragGestures(onDragEnd = { tell(Offset.Zero) }, onDragCancel = { tell(Offset.Zero) }) { change, by ->
                    change.consume()
                    tell(push + by)
                }
            }
    ) {
        val r = size.minDimension / 2
        drawCircle(Kit.Raised, r)
        drawCircle(Look.Spike.copy(alpha = 0.6f), r - 2.dp.toPx(), style = Stroke(3.dp.toPx()))
        // An arrow for each way the chair goes.
        for (turn in 0 until 4) rotate(turn * 90f) {
            val tip = Offset(center.x, r * 0.17f)
            val w = r * 0.13f
            drawPath(Path().apply { moveTo(tip.x - w, tip.y + w); lineTo(tip.x, tip.y); lineTo(tip.x + w, tip.y + w) }, Look.Paper, style = Stroke(r * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(Look.Paper, r * 0.34f, center + push)
        drawCircle(Look.Ink.copy(alpha = 0.22f), r * 0.21f, center + push, style = Stroke(r * 0.035f))
    }
}

private const val PAD = 232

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
