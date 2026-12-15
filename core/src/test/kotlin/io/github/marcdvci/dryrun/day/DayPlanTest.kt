package io.github.marcdvci.dryrun.day

import io.github.marcdvci.dryrun.core.Place
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The model chooses among labels; this code decides what is kept. Answers here are written the way models reply. */
class DayPlanTest {
    private val places = listOf("Door 1", "Bed", "Toilet", "Sofa", "Dining table").mapIndexed { i, n -> Place("uuid-$i", n, emptyList()) }

    @Test
    fun `the service is sent the words and the names of places and furniture, and nothing else about the home`() {
        assertEquals(
            """{"words":"Dad naps on the sofa.","places":[{"name":"Door 1"},{"name":"Bed"},{"name":"Toilet"},{"name":"Sofa"},{"name":"Dining table"}],"furniture":[{"name":"sofa"},{"name":"coffee table"}]}""",
            DayPlan.request("Dad naps on the sofa.", places, listOf("sofa", "coffee table")),
        )
    }

    @Test
    fun `furniture that stays is kept by its label, and only when it was on the list`() {
        val furniture = listOf("sofa", "coffee table")
        assertEquals(setOf("coffee table"), DayPlan.stays("""{"trips":[],"stays":["f2","f9","sofa",3]}""", furniture))
        assertEquals(emptySet<String>(), DayPlan.stays("""{"trips":[]}""", furniture))
        assertEquals(emptySet<String>(), DayPlan.stays("sorry", furniture))
    }

    @Test
    fun `trips between listed places are kept in order, with their time`() {
        val answer = """{"trips":[{"from":"p2","to":"p3","when":"At night."},{"from":"p2","to":"p5","when":"for breakfast"}]}"""
        val trips = DayPlan.read(answer, places)!!
        assertEquals(listOf("Bed to Toilet", "Bed to Dining table"), trips.map { it.name })
        assertEquals(listOf("at night", "for breakfast"), trips.map { it.note })
        assertEquals("uuid-1", trips[0].from.id)
    }

    @Test
    fun `an answer wrapped in a code fence is read`() {
        val answer = "```json\n{\"trips\":[{\"from\":\"p1\",\"to\":\"p4\",\"when\":\"coming home\"}]}\n```"
        assertEquals(listOf("Door 1 to Sofa"), DayPlan.read(answer, places)!!.map { it.name })
    }

    @Test
    fun `a bare list of trips is read too, as qwen4-max sometimes sends it`() {
        val answer = "[\n  {\"from\": \"p2\", \"to\": \"p3\", \"when\": \"at night\"},\n  {\"from\": \"p5\", \"to\": \"p4\", \"when\": \"afternoon nap\"}\n]"
        assertEquals(listOf("Bed to Toilet", "Dining table to Sofa"), DayPlan.read(answer, places)!!.map { it.name })
    }

    @Test
    fun `invented places, trips to nowhere and repeats are dropped`() {
        val answer =
            """{"trips":[{"from":"p9","to":"p1"},{"from":"p2","to":"kitchen"},{"from":"p4","to":"p4"},
               {"from":"p1","to":"p2"},{"from":"p1","to":"p2","when":"again"},{"from":3,"to":"p1"}]}"""
        val trips = DayPlan.read(answer, places)!!
        assertEquals(listOf("Door 1 to Bed"), trips.map { it.name })
        assertNull(trips[0].note)
    }

    @Test
    fun `no more trips are kept than a card shows`() {
        val all = places.indices.flatMap { a -> places.indices.filter { it != a }.map { b -> """{"from":"p${a + 1}","to":"p${b + 1}"}""" } }
        assertEquals(DayPlan.MOST_TRIPS, DayPlan.read("""{"trips":[${all.joinToString(",")}]}""", places)!!.size)
    }

    @Test
    fun `an answer that is not the expected JSON gives nothing, so the usual trips stay`() {
        for (answer in listOf("", "Sure! Here are the trips:", "{}", """{"trips":"p1 to p2"}""", """{"trips":[]}""", "[1,2]", "[]", "42", """{"trips":[{"from":"p1"}]}""")) {
            assertNull(DayPlan.read(answer, places)) { "Kept something from: $answer" }
        }
    }

    @Test
    fun `an answer that reaches beyond the list of places is cut back to it`() {
        val answer = """{"trips":[{"from":"p1","to":"garden"},{"from":"p1","to":"https://example.com"},{"from":"p1","to":"p2","when":"the door is 2 metres wide and more text that goes on"}]}"""
        val trips = DayPlan.read(answer, places)!!
        assertEquals(listOf("Door 1 to Bed"), trips.map { it.name })
        assertTrue(trips[0].note!!.length <= DayPlan.LONGEST_NOTE)
    }

    @Test
    fun `the words are sent as one line of plain text, cut to length`() {
        val sent = (Json.parse(DayPlan.request("a\u0000b\n\n c\t" + "x".repeat(2000), places)) as Map<*, *>)["words"] as String
        assertEquals(DayPlan.LONGEST_WORDS, sent.length)
        assertTrue(sent.startsWith("a b c x"))
    }
}
