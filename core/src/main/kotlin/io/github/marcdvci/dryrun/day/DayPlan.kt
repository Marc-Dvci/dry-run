package io.github.marcdvci.dryrun.day

import io.github.marcdvci.dryrun.core.Place
import io.github.marcdvci.dryrun.core.Trip

/**
 * Turns a person's own words about their day into trips between the places the scan found.
 *
 * The model only chooses: the planner service (in `planner/`) shows it the places by a short label and it answers
 * with labels. This code keeps from the answer only trips between two different places of this home, whatever the
 * service sent. Distances, verdicts and fixes never pass through it.
 */
object DayPlan {
    /** A card shows five trips, and a sixth tile to describe a day. */
    const val MOST_TRIPS = 5

    /** Longest description sent, in characters. */
    const val LONGEST_WORDS = 600

    /** Longest "when" kept from the answer, in characters. */
    const val LONGEST_NOTE = 32

    /** Most places offered to the model: a scan rarely finds more, and the list stays short to read. */
    const val MOST_PLACES = 40

    private const val LONGEST_NAME = 40

    /** The labels the model sees: p1, p2, and so on, in the order of [places]. The service makes the same ones. */
    fun labels(places: List<Place>): Map<String, Place> = places.take(MOST_PLACES).withIndex().associate { (i, p) -> "p${i + 1}" to p }

    /**
     * What is sent to the planner service: the words, and the places and the loose [furniture] by name only. No shape
     * or size leaves the headset.
     */
    fun request(words: String, places: List<Place>, furniture: List<String> = emptyList()): String =
        Json.write(
            mapOf(
                "words" to clean(words, LONGEST_WORDS),
                "places" to labels(places).values.map { mapOf("name" to clean(it.name, LONGEST_NAME)) },
                "furniture" to furniture.take(MOST_PLACES).map { mapOf("name" to clean(it, LONGEST_NAME)) },
            )
        )

    /** The names of the [furniture] that must not be moved, from the service's answer. Unknown labels are dropped. */
    fun stays(answer: String, furniture: List<String>): Set<String> {
        val parsed = runCatching { Json.parse(unfence(answer)) }.getOrNull() as? Map<*, *> ?: return emptySet()
        val byLabel = furniture.take(MOST_PLACES).withIndex().associate { (i, name) -> "f${i + 1}" to name }
        return (parsed["stays"] as? List<*>).orEmpty().mapNotNull { byLabel[(it as? String)?.trim()] }.toSet()
    }

    /**
     * Reads the service's answer. Trips that name a place not on the list, join a place to itself or repeat an
     * earlier trip are dropped. Returns null when the answer is not JSON of the expected shape or no trip is left.
     */
    fun read(answer: String, places: List<Place>): List<Trip>? {
        val byLabel = labels(places)
        // The asked-for {"trips": [...]}, or the bare list some models send instead.
        val wanted =
            when (val parsed = runCatching { Json.parse(unfence(answer)) }.getOrNull()) {
                is Map<*, *> -> parsed["trips"] as? List<*>
                is List<*> -> parsed
                else -> null
            } ?: return null
        val trips = LinkedHashMap<Pair<String, String>, Trip>()
        for (item in wanted) {
            val t = item as? Map<*, *> ?: continue
            val from = byLabel[(t["from"] as? String)?.trim()] ?: continue
            val to = byLabel[(t["to"] as? String)?.trim()] ?: continue
            if (from.id == to.id) continue
            val note = (t["when"] as? String)?.let { clean(it, LONGEST_NOTE).trimEnd('.', ' ').lowercase() }?.ifBlank { null }
            trips.putIfAbsent(from.id to to.id, Trip(from, to, note))
            if (trips.size == MOST_TRIPS) break
        }
        return trips.values.toList().ifEmpty { null }
    }

    /** Models sometimes wrap JSON in a code fence. */
    private fun unfence(s: String): String {
        val t = s.trim()
        if (!t.startsWith("```")) return t
        return t.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    /** One line of plain text: no control characters, no runs of spaces, at most [max] characters. */
    internal fun clean(s: String, max: Int): String =
        s.map { if (it.isISOControl()) ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim().take(max)
}
