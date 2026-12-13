package io.github.marcdvci.dryrun.state

import io.github.marcdvci.dryrun.core.Chair
import io.github.marcdvci.dryrun.core.Change
import io.github.marcdvci.dryrun.core.Kind
import io.github.marcdvci.dryrun.core.SampleFlat
import io.github.marcdvci.dryrun.core.Vec2
import io.github.marcdvci.dryrun.core.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes

/** The cue card's questions, driven the way the card drives them, on the sample flat. */
@OptIn(ExperimentalCoroutinesApi::class)
class RehearsalTest {
    private fun rehearse(block: suspend TestScope.(Rehearsal) -> Unit) =
        runTest(timeout = 3.minutes) {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val rehearsal = Rehearsal(CoroutineScope(dispatcher), dispatcher)
            rehearsal.enter(FLAT, real = false)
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

    private companion object {
        val FLAT = SampleFlat.build()
        val GRIP = Vec2(0.0, -0.55)
        val DIRECTIONS = listOf(Vec2(1.0, 0.0), Vec2(-1.0, 0.0), Vec2(0.0, 1.0), Vec2(0.0, -1.0))
    }
}
