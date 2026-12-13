package io.github.marcdvci.dryrun.state

import io.github.marcdvci.dryrun.core.Advice
import io.github.marcdvci.dryrun.core.Advisor
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.ClearanceMap
import io.github.marcdvci.dryrun.core.Contact
import io.github.marcdvci.dryrun.core.DryRun
import io.github.marcdvci.dryrun.core.Place
import io.github.marcdvci.dryrun.core.Places
import io.github.marcdvci.dryrun.core.Pose
import io.github.marcdvci.dryrun.core.Push
import io.github.marcdvci.dryrun.core.Pusher
import io.github.marcdvci.dryrun.core.Reach
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Squeeze
import io.github.marcdvci.dryrun.core.Trip
import io.github.marcdvci.dryrun.core.TripResult
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.contacts
import io.github.marcdvci.dryrun.day.DayPlan
import io.github.marcdvci.dryrun.day.DayReader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

enum class Step {
    WELCOME,
    LOOKING,
    READY,
}

/** The question the card is asking. One at a time, in this order, and each has a way back. */
enum class Page {
    CHAIR,
    TRIPS,
    TRIP,
    FIX,
    MOVES,
    DAY,
}

/** What became of a description of a day. */
enum class Heard {
    /** The trips on the card are the ones described. */
    UNDERSTOOD,
    /** An answer came back, but it named no place in this room. */
    NO_PLACE,
    /** The planner could not be reached: the headset matched the places by name itself. */
    BY_NAME,
    /** The planner could not be reached, and no place of this room was named: the usual trips stay. */
    UNREACHABLE,
}

/** Asks the planner for trips. It receives the words and the places, and returns its answer, or null without one. */
typealias Planner = suspend (words: String, places: List<Place>) -> String?

/** Everything the windows and the Stage show. The moving chair is kept apart, in [Rehearsal.pose]. */
data class RehearsalState(
    val step: Step = Step.WELCOME,
    val page: Page = Page.CHAIR,
    val real: Boolean = true,
    val chair: Chair = Chair.STANDARD,
    val scan: ScannedRoom? = null,
    val room: Room? = null,
    val places: List<Place> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val results: List<TripResult> = emptyList(),
    val selected: Int? = null,
    val playing: Boolean = false,
    /** Counts the times a trip was started, so starting the same one again plays it from the beginning. */
    val take: Int = 0,
    /** The trip is seen from the seat of the chair, at full size, instead of from above. */
    val seated: Boolean = false,
    val reach: Reach? = null,
    val advice: Advice? = null,
    val adviceWanted: Boolean = false,
    val working: Boolean = false,
    val touching: List<Contact> = emptyList(),
    val found: Map<String, Int> = emptyMap(),
    /** The change just made by "Try it", shown once on the trip it was for. */
    val done: Change? = null,
    /** A day described in the person's own words, while it is written. */
    val words: String = "",
    val planning: Boolean = false,
    val heard: Heard? = null,
    /** The trips come from the person's words rather than from the usual day. */
    val ownDay: Boolean = false,
) {
    val result
        get() = selected?.let(results::getOrNull)

    val removed: List<String>
        get() = scan?.room?.obstacles.orEmpty().filter { room?.get(it.id) == null }.map { it.id }

    /** Furniture that no longer stands where the scan saw it. */
    val moved: List<Pair<String, Vec2>>
        get() {
            val before = scan?.room ?: return emptyList()
            return room?.obstacles.orEmpty().mapNotNull { o ->
                val by = before[o.id]?.let { o.centre - it.centre } ?: return@mapNotNull null
                if (by.length() < 0.01) null else o.id to by
            }
        }

    val worst: Verdict?
        get() = results.maxOfOrNull { it.verdict }

    /** What to do to the room before the chair arrives: every piece taken away or slid since the scan. */
    val moves: List<Change>
        get() {
            val before = scan?.room ?: return emptyList()
            val now = room ?: return emptyList()
            val taken = before.obstacles.filter { now[it.id] == null }.map { Change.Remove(it) }
            val slid =
                now.obstacles.mapNotNull { o ->
                    val was = before[o.id] ?: return@mapNotNull null
                    val by = o.centre - was.centre
                    if (by.length() < 0.01) null else Change.Move(was, by, o)
                }
            return taken + slid
        }
}

/**
 * The rehearsal: which chair, which room, which trips, and what was found. All geometry runs on
 * [compute]; state changes are published from [scope].
 */
class Rehearsal(private val scope: CoroutineScope, private val compute: CoroutineDispatcher) {
    private val mutable = MutableStateFlow(RehearsalState())
    val state: StateFlow<RehearsalState> = mutable.asStateFlow()

    private val mutablePose = MutableStateFlow(Pose(0.0, 0.0, 0.0))
    val pose: StateFlow<Pose> = mutablePose.asStateFlow()

    /** Called for every small move of the chair, so wheels can turn and sounds can play. */
    var onRoll: (Push) -> Unit = {}

    private var map: ClearanceMap? = null
    private var analysis: Job? = null
    private var plan: Job? = null

    fun look() = mutable.update { it.copy(step = Step.LOOKING, found = emptyMap()) }

    fun saw(found: Map<String, Int>) = mutable.update { it.copy(found = found) }

    /** [real] is false for a flat that is not the one around the person. */
    fun enter(scan: ScannedRoom, real: Boolean = true) {
        mutable.update { RehearsalState(step = Step.READY, page = Page.CHAIR, real = real, chair = it.chair, scan = scan, room = scan.room, working = true) }
        analyse(placeChair = true)
    }

    fun leave() {
        analysis?.cancel()
        plan?.cancel()
        mutable.update { RehearsalState(chair = it.chair, real = it.real) }
    }

    fun rehearseIn(real: Boolean) = mutable.update { it.copy(real = real) }

    /** Picks the chair and moves on to the trips. */
    fun choose(chair: Chair) {
        val changed = chair != state.value.chair
        mutable.update { it.copy(chair = chair, page = Page.TRIPS, selected = null, playing = false, done = null) }
        if (changed && state.value.room != null) analyse(select = null)
    }

    fun describeDay() = mutable.update { it.copy(page = Page.DAY, selected = null, playing = false, done = null, heard = null) }

    fun write(words: String) = mutable.update { it.copy(words = words.take(DayPlan.LONGEST_WORDS), heard = null) }

    /** Adds a sentence to what is already written. */
    fun add(sentence: String) = mutable.update { it.copy(words = (it.words.trimEnd() + " " + sentence.trim()).trim().take(DayPlan.LONGEST_WORDS), heard = null) }

    /**
     * Sends the words to [planner] and, if its answer names places in this room, drives those trips instead of the
     * usual ones. Without an answer the headset reads the words itself; if that finds nothing the usual trips stay,
     * and the card says why.
     */
    fun planDay(planner: Planner) {
        val s = state.value
        if (s.words.isBlank() || s.places.isEmpty() || s.planning) return
        mutable.update { it.copy(planning = true, heard = null) }
        plan =
            scope.launch {
                val answer = runCatching { planner(s.words, s.places) }.getOrNull()
                val trips = if (answer != null) DayPlan.read(answer, s.places) else DayReader.read(s.words, s.places)
                if (trips == null) {
                    mutable.update { it.copy(planning = false, heard = if (answer == null) Heard.UNREACHABLE else Heard.NO_PLACE) }
                    return@launch
                }
                mutable.update { it.copy(planning = false, heard = if (answer != null) Heard.UNDERSTOOD else Heard.BY_NAME, trips = trips, ownDay = true, page = Page.TRIPS, selected = null) }
                analyse(select = null)
            }
    }

    /** Back to the trips of an ordinary day, found from the room. */
    fun usualDay() {
        mutable.update { it.copy(trips = emptyList(), ownDay = false, heard = null, page = Page.TRIPS, selected = null) }
        analyse(select = null)
    }

    fun showMoves() = mutable.update { it.copy(page = Page.MOVES, selected = null, playing = false, done = null) }

    /** One question back. */
    fun back() =
        mutable.update {
            when (it.page) {
                Page.CHAIR -> it
                Page.TRIPS -> it.copy(page = Page.CHAIR)
                Page.TRIP, Page.MOVES, Page.DAY -> it.copy(page = Page.TRIPS, selected = null, playing = false, seated = false, touching = emptyList(), done = null)
                Page.FIX -> it.copy(page = Page.TRIP, done = null)
            }
        }

    /** Moves the chair by hand. [grip] is the held point in the chair's frame, [drag] a move over the floor. */
    fun push(grip: Vec2, drag: Vec2): Push? {
        val s = state.value
        val room = s.room ?: return null
        if (s.playing) mutable.update { it.copy(playing = false) }
        val result = Pusher(s.chair, room).push(pose.value, grip, drag)
        mutablePose.value = result.pose
        if (result.blockedBy.map { it.obstacle.id } != s.touching.map { it.obstacle.id }) {
            mutable.update { it.copy(touching = result.blockedBy) }
        }
        onRoll(result)
        return result
    }

    fun release() = mutable.update { it.copy(touching = emptyList()) }

    /** Slides a piece of furniture while it is held; it stays on the floor and out of other things. */
    fun slide(id: String, by: Vec2): Boolean {
        val room = state.value.room ?: return false
        val piece = room[id] ?: return false
        if (!piece.movable) return false
        val moved = piece.moved(by)
        if (!room.accepts(moved, tolerance = 0.03)) return false
        mutable.update { it.copy(room = room.with(moved), advice = null) }
        return true
    }

    /** The furniture was let go: run every trip again. */
    fun settle() = analyse()

    fun putBack() {
        val scan = state.value.scan ?: return
        mutable.update { it.copy(room = scan.room, advice = null, done = null) }
        analyse()
    }

    fun select(index: Int?) {
        val result = index?.let(state.value.results::getOrNull)
        mutable.update {
            it.copy(
                selected = index,
                playing = result?.drive != null,
                take = it.take + 1,
                touching = emptyList(),
                page = if (index == null) Page.TRIPS else Page.TRIP,
                advice = it.advice?.takeIf { a -> a.trip == result?.trip },
                done = if (index == it.selected) it.done else null,
            )
        }
        result?.drive?.poses?.firstOrNull()?.let { mutablePose.value = it }
    }

    /** Gets into the chair: the trip on show starts again, seen from its seat. */
    fun sit() {
        val s = state.value
        if (s.result?.drive == null) return
        mutable.update { it.copy(seated = true) }
        select(s.selected)
    }

    /** Gets out again. The chair stays where it was. */
    fun stand() = mutable.update { it.copy(seated = false, playing = false) }

    /** The chair has come to the end of its drive, or to the thing that stops it. */
    fun arrive() =
        mutable.update { s ->
            val against = s.room?.takeIf { s.result?.stopsAt != null }?.let { contacts(s.chair, pose.value, it, within = TOUCHING) }
            s.copy(playing = false, touching = against.orEmpty())
        }

    /** Puts the chair on a pose of the route being shown. */
    fun follow(pose: Pose, rolled: Double, turned: Double) {
        mutablePose.value = pose
        onRoll(Push(pose, rolled, turned, emptyList()))
    }

    fun addTrip(from: Place, to: Place) {
        mutable.update { it.copy(trips = it.trips + Trip(from, to)) }
        analyse(select = state.value.trips.size - 1)
    }

    fun setTrips(trips: List<Trip>) {
        mutable.update { it.copy(trips = trips) }
        analyse()
    }

    /** Looks for the smallest change that opens the trip on show, or the first one that fails. */
    fun askForAdvice() {
        val s = state.value
        val room = s.room ?: return
        val index = s.selected?.takeIf { s.results[it].verdict != Verdict.CLEAR } ?: s.results.indexOfFirst { it.verdict == s.worst }
        val result = s.results.getOrNull(index) ?: return
        if (s.advice?.trip == result.trip) return mutable.update { it.copy(page = Page.FIX, selected = index, playing = false, seated = false, touching = emptyList()) }
        mutable.update { it.copy(adviceWanted = true, working = true, selected = index, playing = false, seated = false, touching = emptyList(), page = Page.FIX, done = null) }
        analysis?.cancel()
        analysis =
            scope.launch {
                val advice = withContext(compute) { Advisor(room, s.chair, s.results - result).advise(result) }
                mutable.update { it.copy(advice = advice, working = false) }
            }
    }

    fun takeAdvice() {
        val change = state.value.advice?.change ?: return
        val keep = state.value.selected
        mutable.update { s ->
            val room = s.room ?: return@update s
            val shown = s.copy(page = Page.TRIP, done = change)
            when (change) {
                is Change.Move -> shown.copy(room = room.with(change.after))
                is Change.Remove -> shown.copy(room = room.without(change.obstacle.id))
                is Change.OtherChair -> shown.copy(chair = change.chair)
            }
        }
        analyse(select = keep, show = true)
    }

    private fun analyse(placeChair: Boolean = false, select: Int? = state.value.selected, show: Boolean = false) {
        analysis?.cancel()
        mutable.update { it.copy(working = true, playing = false, adviceWanted = false, advice = null, results = emptyList()) }
        analysis =
            scope.launch {
                val s = state.value
                val room = s.room ?: return@launch
                val clearance = withContext(compute) { ClearanceMap.build(room, s.chair) }
                map = clearance
                val places = withContext(compute) { Places(room, s.chair, clearance).find() }
                val trips =
                    if (s.trips.isEmpty()) Places.day(places, room)
                    else s.trips.mapNotNull { t ->
                        val from = places.firstOrNull { it.id == t.from.id } ?: return@mapNotNull null
                        val to = places.firstOrNull { it.id == t.to.id } ?: return@mapNotNull null
                        Trip(from, to, t.note)
                    }
                if (placeChair) startingPose(places, clearance)?.let { mutablePose.value = it }
                mutable.update { it.copy(places = places, trips = trips) }
                val run = DryRun(room, s.chair, clearance)
                val results = ArrayList<TripResult>()
                for (trip in trips) {
                    results.add(withContext(compute) { run.run(trip) })
                    mutable.update { it.copy(results = results.toList()) }
                    yield()
                }
                val start = trips.firstOrNull()?.from?.poses?.firstOrNull() ?: pose.value
                val reach = withContext(compute) { run.reach(start) }
                mutable.update {
                    it.copy(reach = reach, working = false, selected = select?.takeIf { i -> i in results.indices })
                }
                if (show) select(select)
            }
    }

    /** An open spot ahead and to the right of the person: in view, and not between them and the model. */
    private fun startingPose(places: List<Place>, map: ClearanceMap): Pose? =
        (0 until map.size step 37)
            .asSequence()
            .filter { map[it] > 0.12 }
            .map(map::pose)
            .minByOrNull { it.position.distanceTo(Vec2(1.9, -2.8)) }
            ?: places.firstOrNull()?.poses?.firstOrNull()
}

/** How near a thing has to be to be what stopped the chair: one step of a drive. */
private const val TOUCHING = 0.03

/** The spots to mark: those of the trip being shown, or of every trip when none is. */
fun RehearsalState.marks(): List<Squeeze> =
    (result?.squeezes ?: results.flatMap { it.squeezes }).sortedBy { it.clearance }.take(MAX_MARKS)

const val MAX_MARKS = 5
