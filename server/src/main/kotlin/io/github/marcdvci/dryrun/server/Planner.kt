package io.github.marcdvci.dryrun.server

import io.github.marcdvci.dryrun.core.Place
import io.github.marcdvci.dryrun.day.DayPlan
import io.github.marcdvci.dryrun.day.Json
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** An HTTP answer: a status and a JSON body. */
data class Reply(val status: Int, val body: String)

/**
 * The day planner behind the headset: it holds the model key, so the app never does.
 *
 * It takes the person's words and the names of the places their scan found, asks the model to choose trips among
 * them, and answers only with trips the engine's own check keeps. Requests are limited per address and per day,
 * and [off] stops all calls to the model at once.
 */
class Planner(
    private val ask: (instructions: String, question: String) -> String?,
    private val clock: Clock = Clock.systemUTC(),
    private val perAddress: Int = 20,
    private val window: Duration = Duration.ofMinutes(10),
    private val perDay: Int = 2000,
    private val off: () -> Boolean = { false },
) {
    private val recent = HashMap<String, ArrayDeque<Instant>>()
    private var day = LocalDate.MIN
    private var today = 0

    @Synchronized
    fun day(body: String, address: String): Reply {
        if (off()) return error(503, "The planner is switched off.")
        if (body.length > MOST_BYTES) return error(413, "The request is too long.")
        val request = runCatching { Json.parse(body) }.getOrNull() as? Map<*, *> ?: return error(400, "The request is not JSON.")
        val words = (request["words"] as? String)?.takeIf { it.isNotBlank() } ?: return error(400, "There are no words.")
        val places =
            (request["places"] as? List<*>)?.mapNotNull { p ->
                val m = p as? Map<*, *> ?: return@mapNotNull null
                val id = m["id"] as? String ?: return@mapNotNull null
                val name = m["name"] as? String ?: return@mapNotNull null
                Place(id.take(80), name.take(40), emptyList())
            } ?: return error(400, "There are no places.")
        if (places.size < 2) return error(400, "A trip needs two places.")
        if (!allowed(address)) return error(429, "Too many requests. Try again in a few minutes.")
        val answer = ask(DayPlan.INSTRUCTIONS, DayPlan.question(words, places)) ?: return error(502, "The model did not answer.")
        val trips = DayPlan.read(answer, places).orEmpty()
        return Reply(200, DayPlan.answer(trips, places))
    }

    private fun allowed(address: String): Boolean {
        val now = clock.instant()
        val date = LocalDate.ofInstant(now, ZoneOffset.UTC)
        if (date != day) {
            day = date
            today = 0
            recent.clear()
        }
        if (today >= perDay) return false
        val times = recent.getOrPut(address) { ArrayDeque() }
        while (times.isNotEmpty() && times.first() < now - window) times.removeFirst()
        if (times.size >= perAddress) return false
        times.addLast(now)
        today++
        return true
    }

    private fun error(status: Int, message: String) = Reply(status, Json.write(mapOf("error" to message)))

    companion object {
        /** Words and forty place names fit well inside this. */
        const val MOST_BYTES = 8_000
    }
}
