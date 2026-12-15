package io.github.marcdvci.dryrun.day

import io.github.marcdvci.dryrun.core.Place
import io.github.marcdvci.dryrun.core.Trip

/**
 * Reads a described day on the headset itself, with no network: it finds the places by name, or by what people
 * do there, and joins them in the order they are said. It reads English only and knows no grammar beyond "from", "after"
 * and "not", so the planner service is asked first and this answers when the service cannot be reached.
 */
object DayReader {
    /** What points to a place: words for the thing itself, then words for what is done there. */
    private class Clue(val place: String, val names: List<String>, val uses: List<String>)

    private val CLUES =
        listOf(
            Clue("bed", listOf("bed"), listOf("sleep", "sleeps", "asleep", "wakes", "wake")),
            Clue("toilet", listOf("toilet", "toilets", "tolet", "loo", "wc", "bathroom", "lavatory"), emptyList()),
            Clue("basin", listOf("basin", "sink", "washbasin"), listOf("wash", "washes", "shave", "shaves", "brushes")),
            Clue("bath", listOf("bath", "bathtub", "shower", "tub"), listOf("bathes", "showers")),
            Clue("sofa", listOf("sofa", "couch", "settee"), listOf("television", "tv", "nap", "naps")),
            Clue("armchair", listOf("armchair"), emptyList()),
            Clue("dining table", listOf("dining table", "table"), listOf("breakfast", "lunch", "dinner", "supper", "eats", "eat", "meal", "meals")),
            Clue("high table", listOf("high table", "counter", "table"), listOf("breakfast", "lunch", "dinner", "coffee", "eats", "eat")),
            Clue("desk", listOf("desk"), listOf("work", "works", "homework")),
            Clue("window", listOf("window"), listOf("view")),
            Clue("door", listOf("door", "front door"), listOf("comes home", "come home", "arrives", "goes out", "go out", "leaves home", "come in", "comes in")),
        )

    private val TIMES =
        listOf(
            "at night", "in the night", "in the morning", "every morning", "in the afternoon", "every afternoon", "in the evening", "every evening", "at noon",
            "at lunchtime", "before breakfast", "for breakfast", "after breakfast", "before lunch", "for lunch", "after lunch", "before dinner", "for dinner", "after dinner",
            "before bed", "coming home", "breakfast", "lunch", "dinner",
        )

    /** Meals and bedtime also tell the time: "a nap after lunch" goes to the sofa, not to the table. */
    private val CLOCK = setOf("after", "before", "until", "till")
    private val AT_A_TIME = setOf("breakfast", "lunch", "dinner", "supper", "bed")
    private val NOT = setOf("not", "never", "no", "cannot", "don t", "doesn t", "can t", "won t", "without")

    /** "From the sofa" and "leaves the table" say where a trip starts. */
    private val STARTS = setOf("from", "leaves", "leave", "leaving")

    /** What people say of a thing that must not be moved. */
    private val STAYING =
        listOf("stay", "stays", "stay put", "not move", "not be moved", "never move", "t move", "t be moved", "leave the", "leave her", "leave his", "too heavy", "keep the", "keep her", "keep his")

    private class Mention(val place: Place, val clause: String, val starts: Boolean)

    /** The trips between the places [words] speak of, or null when they speak of none of [places]. */
    fun read(words: String, places: List<Place>): List<Trip>? {
        val mentions = clauses(words).filterNot(::leavesInPlace).flatMap { mentions(it, places) }
        if (mentions.isEmpty()) return null
        // A day starts in bed, or at the door of a home without one.
        var at = places.firstOrNull { kind(it) == "bed" } ?: places.firstOrNull { kind(it) == "door" }
        val trips = LinkedHashMap<Pair<String, String>, Trip>()
        mentions.forEachIndexed { i, m ->
            val from = at
            at = m.place
            val arrives = i == 0 && kind(m.place) == "door" && mentions.size > 1
            if (m.starts || arrives || from == null || from.id == m.place.id) return@forEachIndexed
            if (trips.size < DayPlan.MOST_TRIPS) trips.putIfAbsent(from.id to m.place.id, Trip(from, m.place, time(m.clause)))
        }
        return trips.values.toList().ifEmpty { null }
    }

    /** The [furniture] that [words] want left where it is: "the sofa stays", "don't move her armchair". */
    fun stays(words: String, furniture: List<String>): Set<String> =
        clauses(words).filter(::leavesInPlace).flatMap { c -> furniture.filter { " ${it.lowercase()} " in " $c " } }.toSet()

    private fun leavesInPlace(clause: String) = STAYING.any { " $it " in " $clause " }

    private fun clauses(words: String): List<String> =
        DayPlan.clean(words, DayPlan.LONGEST_WORDS)
            .lowercase()
            .split(Regex("[.;!?,]+|\\bthen\\b"))
            .map { it.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() }
            .filter { it.isNotEmpty() }

    private fun mentions(clause: String, places: List<Place>): List<Mention> {
        val said = clause.split(' ')
        if (said.any { it in NOT } || NOT.any { ' ' in it && " $it " in " $clause " }) return emptyList()
        val found = ArrayList<Pair<Int, Mention>>()
        for (place in places) {
            val clue = CLUES.firstOrNull { it.place == kind(place) } ?: Clue(kind(place), listOf(kind(place)), emptyList())
            val full = place.name.lowercase()
            // The full name first, for "door 2". A place with a number answers to nothing less, or both doors would.
            val at =
                position(full, said)
                    ?: if (numbered(place) && places.count { kind(it) == kind(place) } > 1) null
                    else (clue.names + clue.uses).firstNotNullOfOrNull { position(it, said) }
            if (at != null) found.add(at to Mention(place, clause, starts = starts(said, at)))
        }
        // "The dining table" is not also a table of another kind: the longer name at a spot wins.
        return found.sortedBy { it.first }.map { it.second }
    }

    private fun starts(said: List<String>, at: Int): Boolean {
        val before = said.getOrNull(at - 1)
        return (if (before == "the" || before == "her" || before == "his" || before == "my") said.getOrNull(at - 2) else before) in STARTS
    }

    /** Where [phrase] is said, leaving out "after lunch" and the like. */
    private fun position(phrase: String, said: List<String>): Int? {
        val wanted = phrase.split(' ')
        return (0..said.size - wanted.size).firstOrNull { i ->
            said.subList(i, i + wanted.size) == wanted && !(phrase in AT_A_TIME && said.getOrNull(i - 1) in CLOCK)
        }
    }

    private fun time(clause: String): String? = TIMES.firstOrNull { " $it " in " $clause " }?.let { if (it in AT_A_TIME) "for $it" else it }

    private fun numbered(place: Place) = place.name.substringAfterLast(' ', "").toIntOrNull() != null

    private fun kind(place: Place) = (if (numbered(place)) place.name.substringBeforeLast(' ') else place.name).lowercase()
}
