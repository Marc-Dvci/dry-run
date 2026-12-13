package io.github.marcdvci.dryrun.server

import io.github.marcdvci.dryrun.day.DayPlan
import io.github.marcdvci.dryrun.day.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The planner's HTTP behaviour, with the model replaced by recorded answers. */
class PlannerTest {
    private val request =
        Json.write(mapOf("words" to "Up at night for the toilet.", "places" to listOf(mapOf("id" to "a1", "name" to "Bed"), mapOf("id" to "b2", "name" to "Toilet"))))

    private class TestClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC

        override fun withZone(zone: java.time.ZoneId?) = this

        override fun instant() = now
    }

    private fun planner(answer: String? = """{"trips":[{"from":"p1","to":"p2","when":"at night"}]}""", clock: Clock = Clock.systemUTC(), off: Boolean = false, perDay: Int = 2000) =
        Planner(ask = { _, _ -> answer }, clock = clock, perAddress = 3, window = Duration.ofMinutes(10), perDay = perDay, off = { off })

    @Test
    fun `a day comes back as trips by label`() {
        val reply = planner().day(request, "1.2.3.4")
        assertEquals(200, reply.status)
        assertEquals("""{"trips":[{"from":"p1","to":"p2","when":"at night"}]}""", reply.body)
    }

    @Test
    fun `the model is asked with the engine's instructions and the labelled places`() {
        var seen: Pair<String, String>? = null
        Planner(ask = { i, q -> seen = i to q; """{"trips":[]}""" }).day(request, "1.2.3.4")
        assertEquals(DayPlan.INSTRUCTIONS, seen!!.first)
        assertEquals("Places:\np1: Bed\np2: Toilet\n\nDescription:\nUp at night for the toilet.", seen!!.second)
    }

    @Test
    fun `invented places in the model's answer never leave the server`() {
        val reply = planner("""{"trips":[{"from":"p1","to":"p7"},{"from":"p1","to":"garden"}]}""").day(request, "1.2.3.4")
        assertEquals(200, reply.status)
        assertEquals("""{"trips":[]}""", reply.body)
    }

    @Test
    fun `no answer from the model is a bad gateway`() {
        assertEquals(502, planner(answer = null).day(request, "1.2.3.4").status)
    }

    @Test
    fun `malformed requests are refused before the model is asked`() {
        var asked = 0
        val p = Planner(ask = { _, _ -> asked++; null })
        val cases =
            listOf(
                "not json",
                "{}",
                Json.write(mapOf("words" to "  ", "places" to emptyList<Any>())),
                Json.write(mapOf("words" to "hello")),
                Json.write(mapOf("words" to "hello", "places" to listOf(mapOf("id" to "a", "name" to "Bed")))),
                "x".repeat(Planner.MOST_BYTES + 1),
            )
        val statuses = cases.map { p.day(it, "1.2.3.4").status }
        assertEquals(listOf(400, 400, 400, 400, 400, 413), statuses)
        assertEquals(0, asked)
    }

    @Test
    fun `each address gets a few requests in ten minutes, then waits`() {
        val clock = TestClock(Instant.parse("2027-01-10T10:00:00Z"))
        val p = planner(clock = clock)
        repeat(3) { assertEquals(200, p.day(request, "1.2.3.4").status) }
        assertEquals(429, p.day(request, "1.2.3.4").status)
        assertEquals(200, p.day(request, "5.6.7.8").status)
        clock.now = clock.now + Duration.ofMinutes(11)
        assertEquals(200, p.day(request, "1.2.3.4").status)
    }

    @Test
    fun `the day's limit stops every address until the next day`() {
        val clock = TestClock(Instant.parse("2027-01-10T23:00:00Z"))
        val p = planner(clock = clock, perDay = 2)
        assertEquals(200, p.day(request, "a").status)
        assertEquals(200, p.day(request, "b").status)
        assertEquals(429, p.day(request, "c").status)
        clock.now = Instant.parse("2027-01-11T00:01:00Z")
        assertEquals(200, p.day(request, "c").status)
    }

    @Test
    fun `switched off, the planner answers 503 and never calls the model`() {
        var asked = false
        val reply = Planner(ask = { _, _ -> asked = true; null }, off = { true }).day(request, "1.2.3.4")
        assertEquals(503, reply.status)
        assertFalse(asked)
    }

    @Test
    fun `the text of a chat completion is read from its first choice`() {
        val completion = """{"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":"{\"trips\":[]}"}}],"usage":{"total_tokens":120}}"""
        assertEquals("""{"trips":[]}""", Model.content(completion))
        assertNull(Model.content("""{"error":{"message":"Invalid key"}}"""))
        assertNull(Model.content("<html>Bad gateway</html>"))
        assertTrue(Model.content("""{"choices":[]}""") == null)
    }
}
