package io.github.marcdvci.dryrun.day

import io.github.marcdvci.dryrun.core.Place
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** The reader on the headset, alone and on the same described days the models are scored on. */
class DayReaderTest {
    private fun home(vararg names: String) = names.mapIndexed { i, n -> Place("id-$i", n, emptyList()) }

    private val flat = home("Bed", "Toilet", "Basin", "Bath", "Door", "Sofa", "Dining table")

    private fun read(words: String, places: List<Place> = flat) = DayReader.read(words, places)?.map { it.name }

    @Test
    fun `the sentences one can tap are all understood, with their time`() {
        val trips = DayReader.read("Up at night for the toilet. Breakfast at the dining table. A nap on the sofa after lunch.", flat)!!
        assertEquals(listOf("Bed to Toilet", "Toilet to Dining table", "Dining table to Sofa"), trips.map { it.name })
        assertEquals(listOf("at night", "for breakfast", "after lunch"), trips.map { it.note })
    }

    @Test
    fun `a day starts where the words say, or else in bed`() {
        assertEquals(listOf("Sofa to Door"), read("I go from the sofa to the door."))
        assertEquals(listOf("Bed to Sofa"), read("A nap on the sofa."))
        assertEquals(listOf("Door to Sofa"), read("She comes home, then the sofa."))
    }

    @Test
    fun `furniture that must stay is heard, and is not a trip to it`() {
        val loose = listOf("sofa", "armchair", "coffee table")
        for ((words, stays) in
            listOf(
                "The sofa stays where it is." to setOf("sofa"),
                "Don't move her armchair." to setOf("armchair"),
                "Up at night for the toilet. The coffee table must not be moved." to setOf("coffee table"),
                "A nap on the sofa after lunch." to emptySet(),
            )) assertEquals(stays, DayReader.stays(words, loose)) { words }
        assertNull(read("The sofa stays where it is."))
        assertEquals(listOf("Bed to Toilet"), read("Up at night for the toilet. Don't move the sofa."))
    }

    @Test
    fun `a home without a bed starts at its door`() {
        assertEquals(listOf("Door to Sofa"), read("A nap on the sofa.", home("Sofa", "Door")))
    }

    @Test
    fun `a meal that tells the time is not a trip to the table`() {
        assertEquals(listOf("Bed to Sofa"), read("On the sofa after lunch until dinner."))
    }

    @Test
    fun `a place someone does not use is left out`() {
        assertEquals(listOf("Bed to Toilet"), read("He can't use the bath. Only the toilet."))
    }

    @Test
    fun `two doors answer to their numbers only`() {
        val room = home("Door 1", "Door 2", "Sofa")
        assertEquals(listOf("Door 1 to Sofa", "Sofa to Door 2"), read("In by door 1, the sofa, out by door 2.", room))
        assertNull(read("Out by the door.", room))
    }

    @Test
    fun `words that name no place give nothing`() {
        for (words in listOf("", "   ", "He is 82 and likes jazz.", "She wants to reach the garden.", "Он любит джаз")) assertNull(read(words), words)
    }

    @Test
    fun `a day of one place gives no trip`() = assertNull(read("He stays in bed."))

    @Test
    fun `no more trips are read than a card shows`() {
        assertEquals(DayPlan.MOST_TRIPS, read("Toilet, basin, bath, sofa, door, bed, dining table.")!!.size)
    }

    @Test
    fun `on the described days it reads most trips and never a place the home lacks`() {
        val root = Json.parse(File("../planner/cases/days.json").readText()) as Map<*, *>
        val homes = root["homes"] as Map<*, *>
        var right = 0
        var wanted = 0
        for (c in (root["cases"] as List<*>) + (root["more"] as List<*>)) {
            c as Map<*, *>
            val names = (homes[c["home"]] as List<*>).map { it as String }
            val got = DayReader.read(c["words"] as String, home(*names.toTypedArray())).orEmpty()
            assertTrue(got.all { it.from.name in names && it.to.name in names })
            val expected = c["trips"] as List<*>
            val good = expected.withIndex().count { (i, e) -> e as Map<*, *>; got.getOrNull(i)?.let { it.to.name == e["to"] && it.from.name in e["from"] as List<*> } == true }
            right += good
            wanted += expected.size
            if (good != expected.size || got.size != expected.size) println("${c["name"]}: ${got.joinToString { it.name }}")
        }
        println("The reader on the headset gets $right of $wanted trips")
        assertTrue(right >= 44, "$right of $wanted")
    }
}
