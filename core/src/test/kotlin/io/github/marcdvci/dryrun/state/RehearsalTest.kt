package io.github.marcdvci.dryrun.state

import io.github.marcdvci.dryrun.core.CareBed
import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.Room
import io.github.marcdvci.dryrun.core.RoomBuilder
import io.github.marcdvci.dryrun.core.SampleFlat
import io.github.marcdvci.dryrun.core.ScannedRoom
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Verdict
import io.github.marcdvci.dryrun.core.clearance
import io.github.marcdvci.dryrun.core.wrapAngle
import io.github.marcdvci.dryrun.day.DayPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes

/** The cue card's questions, driven the way the card drives them, on the sample flat. */
@OptIn(ExperimentalCoroutinesApi::class)
class RehearsalTest {
    private fun rehearse(home: ScannedRoom = FLAT, block: suspend TestScope.(Rehearsal) -> Unit) =
        runTest(timeout = 3.minutes) {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val rehearsal = Rehearsal(CoroutineScope(dispatcher), dispatcher)
            rehearsal.enter(home, real = false)
            advanceUntilIdle()
            block(rehearsal)
        }

    private val Rehearsal.now
        get() = state.value

    private fun Rehearsal.trip(name: String) = now.trips.indexOfFirst { it.name == name }.also { check(it >= 0) { "No trip $name in ${now.trips}" } }

    @Test
    fun `a rehearsal opens on the chair question with every trip already driven`() = rehearse { r ->
        assertEquals(Step.READY, r.now.step)
        assertEquals(Page.CHAIR, r.now.page)
        assertFalse(r.now.working)
        assertTrue(r.now.trips.isNotEmpty())
        assertEquals(r.now.trips.size, r.now.results.size)
    }

    @Test
    fun `keeping the same chair moves on without driving the trips again`() = rehearse { r ->
        val before = r.now.results
        r.choose(Chair.STANDARD)
        assertEquals(Page.TRIPS, r.now.page)
        assertSame(before, r.now.results)
        assertFalse(r.now.working)
    }

    @Test
    fun `another chair drives every trip again`() = rehearse { r ->
        val before = r.now.results
        r.choose(Chair.TRANSIT)
        assertTrue(r.now.working)
        advanceUntilIdle()
        assertEquals(Chair.TRANSIT, r.now.chair)
        assertEquals(Page.TRIPS, r.now.page)
        assertNotSame(before, r.now.results)
        assertEquals(r.now.trips.size, r.now.results.size)
    }

    @Test
    fun `a trip opens on its own page and the chair starts along its route`() = rehearse { r ->
        val i = r.trip("Door to Bed")
        r.select(i)
        assertEquals(Page.TRIP, r.now.page)
        assertEquals(i, r.now.selected)
        val drive = r.now.results[i].drive
        assertEquals(drive != null, r.now.playing)
        drive?.let { assertEquals(it.poses.first(), r.pose.value) }
    }

    @Test
    fun `the way back goes one question at a time`() = rehearse { r ->
        r.choose(Chair.STANDARD)
        r.select(r.trip("Door to Bed"))
        r.askForAdvice()
        advanceUntilIdle()
        assertEquals(Page.FIX, r.now.page)
        r.back()
        assertEquals(Page.TRIP, r.now.page)
        r.back()
        assertEquals(Page.TRIPS, r.now.page)
        assertEquals(null, r.now.selected)
        r.back()
        assertEquals(Page.CHAIR, r.now.page)
        r.back()
        assertEquals(Page.CHAIR, r.now.page)
    }

    @Test
    fun `the hall is fixed by taking the cabinet away, and then the trip passes`() = rehearse { r ->
        val i = r.trip("Door to Bed")
        assertEquals(Verdict.STUCK, r.now.results[i].verdict)
        r.select(i)
        r.askForAdvice()
        assertEquals(Page.FIX, r.now.page)
        assertTrue(r.now.working)
        advanceUntilIdle()
        val change = r.now.advice?.change
        assertTrue(change is Change.Remove) { "Expected a removal, got $change" }
        assertEquals("cabinet", (change as Change.Remove).obstacle.name)
        assertEquals(Verdict.CLEAR, r.now.advice!!.after.verdict)

        r.takeAdvice()
        advanceUntilIdle()
        assertEquals(Page.TRIP, r.now.page)
        assertEquals(change, r.now.done)
        assertEquals(Verdict.CLEAR, r.now.results[i].verdict)
        assertEquals(listOf(change.obstacle.id), r.now.moves.map { (it as Change.Remove).obstacle.id })
    }

    @Test
    fun `asking again for the same trip shows the fix already found`() = rehearse { r ->
        r.select(r.trip("Door to Bed"))
        r.askForAdvice()
        advanceUntilIdle()
        val first = r.now.advice
        assertNotNull(first)
        r.back()
        r.askForAdvice()
        assertEquals(Page.FIX, r.now.page)
        assertFalse(r.now.working)
        assertSame(first, r.now.advice)
    }

    @Test
    fun `putting everything back restores the scanned room and its verdicts`() = rehearse { r ->
        val i = r.trip("Door to Bed")
        r.select(i)
        r.askForAdvice()
        advanceUntilIdle()
        r.takeAdvice()
        advanceUntilIdle()
        r.putBack()
        advanceUntilIdle()
        assertTrue(r.now.moves.isEmpty())
        assertSame(FLAT.room, r.now.room)
        assertEquals(Verdict.STUCK, r.now.results[i].verdict)
    }

    @Test
    fun `a piece slid by hand is on the moving list with the distance it went`() = rehearse { r ->
        val table = r.now.room!!.obstacles.first { it.name == "coffee table" }
        val slid = DIRECTIONS.firstOrNull { r.slide(table.id, it * 0.15) }
        assertNotNull(slid) { "The coffee table could not slide 15 cm in any direction" }
        val move = r.now.moves.single() as Change.Move
        assertEquals(table.id, move.obstacle.id)
        assertEquals(0.15, move.distance, 1e-9)
    }

    @Test
    fun `walls and doors stay where the scan found them`() = rehearse { r ->
        val fixed = r.now.room!!.obstacles.filter { it.kind == Kind.WALL || it.kind == Kind.DOOR }
        assertTrue(fixed.isNotEmpty())
        for (o in fixed) assertFalse(r.slide(o.id, Vec2(0.1, 0.0))) { "${o.name} moved" }
        assertTrue(r.now.moves.isEmpty())
    }

    @Test
    fun `a piece cannot be slid into another`() = rehearse { r ->
        val room = r.now.room!!
        val sofa = room.obstacles.first { it.name == "sofa" }
        val table = room.obstacles.first { it.name == "coffee table" }
        assertFalse(r.slide(sofa.id, table.centre - sofa.centre))
        assertSame(room, r.now.room)
    }

    @Test
    fun `pushing the chair into something says what it touches, and letting go clears it`() = rehearse { r ->
        repeat(400) { if (r.now.touching.isEmpty()) r.push(GRIP, Vec2(0.0, -0.03)) }
        assertTrue(r.now.touching.isNotEmpty()) { "Twelve metres ahead and nothing touched" }
        r.release()
        assertTrue(r.now.touching.isEmpty())
    }

    @Test
    fun `leaving forgets the room and keeps the chair`() = rehearse { r ->
        r.choose(Chair.POWERED)
        advanceUntilIdle()
        r.leave()
        assertEquals(Step.WELCOME, r.now.step)
        assertEquals(null, r.now.room)
        assertEquals(Chair.POWERED, r.now.chair)
    }

    @Test
    fun `the floor marks are the tightest spots, five at most`() = rehearse { r ->
        val marks = r.now.marks()
        assertTrue(marks.isNotEmpty())
        assertTrue(marks.size <= MAX_MARKS)
        assertEquals(marks.sortedBy { it.clearance }, marks)
    }

    @Test
    fun `a day described in words replaces the usual trips with the ones it names`() = rehearse { r ->
        val label = DayPlan.labels(r.now.places).entries.associate { (k, v) -> v.name to k }
        var heard: Pair<String, List<String>>? = null
        r.describeDay()
        assertEquals(Page.DAY, r.now.page)
        r.write("Mum gets up at night to use the toilet.")
        r.planDay { words, places, _ ->
            heard = words to places.map { it.name }
            """{"trips":[{"from":"${label["Bed"]}","to":"${label["Toilet"]}","when":"at night"}]}"""
        }
        advanceUntilIdle()
        assertEquals("Mum gets up at night to use the toilet." to r.now.places.map { it.name }, heard)
        assertEquals(Heard.UNDERSTOOD, r.now.heard)
        assertEquals(Page.TRIPS, r.now.page)
        assertEquals(listOf("Bed to Toilet"), r.now.trips.map { it.name })
        assertEquals("at night", r.now.trips[0].note)
        assertTrue(r.now.ownDay)
        assertEquals(1, r.now.results.size)
        assertEquals(Verdict.STUCK, r.now.results[0].verdict)
    }

    @Test
    fun `without an answer the headset reads the words itself and says so`() = rehearse { r ->
        for (silent in listOf<Planner>({ _, _, _ -> null }, { _, _, _ -> throw java.io.IOException("No network") })) {
            r.describeDay()
            r.write("Up at night for the toilet.")
            r.planDay(silent)
            advanceUntilIdle()
            assertEquals(Heard.BY_NAME, r.now.heard)
            assertEquals(listOf("Bed to Toilet"), r.now.trips.map { it.name })
            assertEquals(1, r.now.results.size)
            assertTrue(r.now.ownDay)
            assertFalse(r.now.planning)
            r.usualDay()
            advanceUntilIdle()
        }
    }

    @Test
    fun `without an answer and without a place in the words the usual trips stay`() = rehearse { r ->
        val usual = r.now.trips
        r.describeDay()
        r.write("She likes the garden.")
        r.planDay { _, _, _ -> null }
        advanceUntilIdle()
        assertEquals(Heard.UNREACHABLE, r.now.heard)
        assertEquals(Page.DAY, r.now.page)
        assertEquals(usual, r.now.trips)
        assertFalse(r.now.ownDay)
    }

    @Test
    fun `a trip described without a time is still one's own day`() = rehearse { r ->
        val label = DayPlan.labels(r.now.places).entries.associate { (k, v) -> v.name to k }
        r.write("Bed, then sofa.")
        r.planDay { _, _, _ -> """{"trips":[{"from":"${label["Bed"]}","to":"${label["Sofa"]}"}]}""" }
        advanceUntilIdle()
        assertTrue(r.now.ownDay)
    }

    @Test
    fun `an answer that names no place in this room keeps the usual trips`() = rehearse { r ->
        val usual = r.now.trips
        r.describeDay()
        r.write("She likes the garden.")
        r.planDay { _, _, _ -> """{"trips":[]}""" }
        advanceUntilIdle()
        assertEquals(Heard.NO_PLACE, r.now.heard)
        assertEquals(usual, r.now.trips)
        assertFalse(r.now.ownDay)
    }

    @Test
    fun `tapped sentences are added one after the other`() = rehearse { r ->
        r.add("Up at night for the toilet.")
        r.add("  A nap on the sofa after lunch. ")
        assertEquals("Up at night for the toilet. A nap on the sofa after lunch.", r.now.words)
        r.write("x".repeat(DayPlan.LONGEST_WORDS))
        r.add("More.")
        assertEquals(DayPlan.LONGEST_WORDS, r.now.words.length)
    }

    @Test
    fun `nothing is sent while there are no words`() = rehearse { r ->
        var asked = false
        r.describeDay()
        r.write("   ")
        r.planDay { _, _, _ -> asked = true; null }
        advanceUntilIdle()
        assertFalse(asked)
        assertFalse(r.now.planning)
    }

    @Test
    fun `the usual day can always be brought back`() = rehearse { r ->
        val usual = r.now.trips
        val label = DayPlan.labels(r.now.places).entries.associate { (k, v) -> v.name to k }
        r.write("Naps on the sofa.")
        r.planDay { _, _, _ -> """{"trips":[{"from":"${label["Bed"]}","to":"${label["Sofa"]}","when":"after lunch"}]}""" }
        advanceUntilIdle()
        r.usualDay()
        advanceUntilIdle()
        assertEquals(usual, r.now.trips)
        assertFalse(r.now.ownDay)
        assertEquals(usual.size, r.now.results.size)
    }

    @Test
    fun `sitting in the chair starts the trip on show again, and standing up leaves the chair there`() = rehearse { r ->
        r.sit()
        assertFalse(r.now.seated)
        r.select(r.trip("Door to Bed"))
        val start = r.pose.value
        r.follow(start.copy(x = start.x + 0.5), 0.5, 0.0)
        r.sit()
        assertTrue(r.now.seated)
        assertTrue(r.now.playing)
        assertEquals(start, r.pose.value)
        r.follow(start.copy(x = start.x + 0.2), 0.2, 0.0)
        r.stand()
        assertFalse(r.now.seated)
        assertFalse(r.now.playing)
        assertEquals(start.x + 0.2, r.pose.value.x)
        assertEquals(Page.TRIP, r.now.page)
    }

    @Test
    fun `every way out of a trip also gets out of the chair`() = rehearse { r ->
        val i = r.trip("Door to Bed")
        for (leave in listOf<(Rehearsal) -> Unit>({ it.back() }, { it.askForAdvice() })) {
            r.select(i)
            r.sit()
            leave(r)
            advanceUntilIdle()
            assertFalse(r.now.seated)
            assertTrue(r.now.touching.isEmpty())
        }
    }

    @Test
    fun `a chair that halts touches the things the card says it is stuck between`() = rehearse { r ->
        r.select(r.trip("Door to Bed"))
        val result = r.now.result!!
        assertEquals(Verdict.STUCK, result.verdict)
        r.follow(result.drive!!.poses[result.stopsAt!!], 0.0, 0.0)
        r.arrive()
        assertFalse(r.now.playing)
        val touched = r.now.touching.map { it.obstacle.id }.toSet()
        val stuckOn = result.squeezes.filter { it.verdict == Verdict.STUCK }.flatMap { it.between }.map { it.id }.toSet()
        assertTrue(touched.intersect(stuckOn).isNotEmpty()) { "Touches $touched, stuck between $stuckOn" }
        r.select(r.now.selected)
        assertTrue(r.now.touching.isEmpty())
    }

    @Test
    fun `a home with a bed goes straight from the chair to the trips`() = rehearse { r ->
        assertFalse(r.now.asksForBed)
        r.choose(Chair.STANDARD)
        assertEquals(Page.TRIPS, r.now.page)
    }

    @Test
    fun `a home without a bed is asked about one, and only the chair is a full answer`() = rehearse(NO_BED) { r ->
        assertTrue(r.now.asksForBed)
        val results = r.now.results
        r.choose(Chair.STANDARD)
        assertEquals(Page.BED, r.now.page)
        r.noBed()
        assertEquals(Page.TRIPS, r.now.page)
        assertSame(results, r.now.results)
        r.back()
        assertEquals(Page.CHAIR, r.now.page)
    }

    @Test
    fun `a hospital bed joins the room, the trips and the moving list`() = rehearse(NO_BED) { r ->
        r.choose(Chair.TRANSIT)
        r.bringBed()
        assertTrue(r.now.placing)
        advanceUntilIdle()
        val bed = r.now.bed
        assertNotNull(bed)
        assertTrue(r.now.room!!.accepts(bed!!))
        assertEquals(Page.TRIPS, r.now.page)
        assertTrue(r.now.trips.any { it.to.name == "Hospital bed" }) { "No trip to the bed in ${r.now.trips.map { it.name }}" }
        assertEquals(r.now.trips.size, r.now.results.size)
        assertEquals(listOf<Change>(Change.Bring(bed)), r.now.moves)
        r.noBed()
        advanceUntilIdle()
        assertEquals(null, r.now.bed)
        assertTrue(r.now.moves.isEmpty())
        assertTrue(r.now.trips.none { "Hospital" in it.name })
    }

    @Test
    fun `a room with no wall long enough says so, and only the chair comes`() = rehearse(CUPBOARD) { r ->
        r.choose(Chair.TRANSIT)
        r.bringBed()
        advanceUntilIdle()
        assertTrue(r.now.noRoomForBed)
        assertFalse(r.now.placing)
        assertEquals(null, r.now.bed)
        assertEquals(Page.BED, r.now.page)
        r.noBed()
        assertEquals(Page.TRIPS, r.now.page)
        assertFalse(r.now.noRoomForBed)
    }

    @Test
    fun `the search for a place can be called off`() = rehearse(NO_BED) { r ->
        r.choose(Chair.TRANSIT)
        r.bringBed()
        r.noBed()
        advanceUntilIdle()
        assertEquals(null, r.now.bed)
        assertFalse(r.now.placing)
        assertEquals(r.now.trips.size, r.now.results.size)
    }

    @Test
    fun `looking around counts what was seen, until the room is there`() = rehearse { r ->
        r.rehearseIn(real = true)
        r.look()
        assertEquals(Step.LOOKING, r.now.step)
        r.saw(mapOf("SOFA" to 1, "DOOR" to 2))
        assertEquals(2, r.now.found["DOOR"])
        r.enter(FLAT, real = true)
        assertEquals(Step.READY, r.now.step)
        assertTrue(r.now.found.isEmpty())
        assertTrue(r.now.real)
    }

    @Test
    fun `the pad rolls the chair at walking pace and turns it gently`() = rehearse { r ->
        r.select(r.trip("Bed to Toilet"))
        r.sit()
        val from = r.pose.value
        val back = r.drive(Vec2(0.0, -1.0), 0.1)!!
        assertEquals(0.07, from.position.distanceTo(back.pose.position), 0.001)
        val turned = r.drive(Vec2(1.0, 0.0), 0.1)!!
        val degrees = Math.toDegrees(abs(wrapAngle(turned.pose.yaw - back.pose.yaw)))
        assertTrue(degrees in 1.0..2.81) { "Turned $degrees degrees in a tenth of a second" }
    }

    @Test
    fun `the bed can be slid and turned, and stays when everything else is put back`() = rehearse(NO_BED) { r ->
        r.choose(Chair.TRANSIT)
        r.bringBed()
        advanceUntilIdle()
        val first = CareBed.poseOf(r.now.bed!!)
        assertTrue(DIRECTIONS.any { r.slide(CareBed.ID, it * 0.1) })
        r.settle()
        advanceUntilIdle()
        assertNotEquals(first.position, CareBed.poseOf(r.now.bed!!).position)
        val before = CareBed.poseOf(r.now.bed!!)
        r.turnBed()
        advanceUntilIdle()
        val after = r.now.bed!!
        assertTrue(r.now.room!!.accepts(after))
        assertEquals(PI / 2, abs(wrapAngle(CareBed.poseOf(after).yaw - before.yaw)), 1e-6)
        r.putBack()
        advanceUntilIdle()
        assertEquals(after, r.now.bed)
    }

    @Test
    fun `a chair of one's own size drives every trip again`() = rehearse { r ->
        r.askSize()
        assertEquals(Page.SIZE, r.now.page)
        repeat(4) { r.resize(wider = 0.01) }
        r.resize(longer = -0.02)
        assertEquals(Chair.STANDARD, r.now.chair)
        r.keepSize()
        advanceUntilIdle()
        assertEquals(0.70, r.now.chair.width, 1e-9)
        assertEquals(1.05, r.now.chair.length, 1e-9)
        assertEquals(Page.TRIPS, r.now.page)
        assertEquals(null, r.now.sizing)
        assertEquals(0.80, r.now.results[r.trip("Door to Bed")].squeezes.first { it.opening != null }.needed, 1e-9)
    }

    @Test
    fun `the person in the seat takes over, and furniture stops them`() = rehearse { r ->
        assertEquals(null, r.wheel(0.02, 0.02))
        r.select(r.trip("Door to Bed"))
        r.sit()
        var rolled = 0.0
        repeat(400) { if (r.now.touching.isEmpty()) rolled += r.wheel(0.02, 0.02)!!.rolled }
        assertFalse(r.now.playing)
        assertTrue(r.now.byHand)
        assertTrue(rolled > 0.5) { "Only rolled $rolled m" }
        assertTrue("cabinet" in r.now.caught!!.between.map { it.name })
        assertTrue(clearance(r.now.chair, r.pose.value, r.now.room!!) >= -0.001)
        val stopped = r.pose.value
        r.wheel(-0.05, -0.05)
        assertTrue(r.now.touching.isEmpty())
        assertEquals(0.05, stopped.position.distanceTo(r.pose.value.position), 0.002)
        r.sit()
        assertTrue(r.now.playing)
        assertFalse(r.now.byHand)
    }

    @Test
    fun `furniture the person wants left alone is neither slid nor proposed`() = rehearse { r ->
        r.write("The cabinet stays where it is.")
        var asked = emptyList<String>()
        val usual = r.now.trips
        r.planDay { _, _, furniture -> asked = furniture; """{"trips":[],"stays":["f${furniture.indexOf("cabinet") + 1}"]}""" }
        advanceUntilIdle()
        assertTrue("cabinet" in asked && "wall" !in asked) { "Asked about $asked" }
        assertEquals(setOf("cabinet"), r.now.stays)
        assertEquals(usual, r.now.trips)
        assertEquals(Page.TRIPS, r.now.page)
        val hall = r.now.room!!.obstacles.first { it.name == "cabinet" && it.movable }
        assertTrue(DIRECTIONS.none { r.slide(hall.id, it * 0.02) })
        r.select(r.trip("Door to Bed"))
        r.askForAdvice()
        advanceUntilIdle()
        assertTrue(r.now.advice?.change !is Change.Move && r.now.advice?.change !is Change.Remove) { "Proposed ${r.now.advice?.change}" }
    }

    private companion object {
        val FLAT = SampleFlat.build()
        val NO_BED = RoomBuilder(SampleFlat.scan().filterNot { it.label == "BED" }).build("No bed")!!
        val CUPBOARD = ScannedRoom(Room("Cupboard", listOf(Vec2(0.0, 0.0), Vec2(2.0, 0.0), Vec2(2.0, 2.0), Vec2(0.0, 2.0)), emptyList()), 0.0, emptyMap())
        val GRIP = Vec2(0.0, -0.55)
        val DIRECTIONS = listOf(Vec2(1.0, 0.0), Vec2(-1.0, 0.0), Vec2(0.0, 1.0), Vec2(0.0, -1.0))
    }
}
