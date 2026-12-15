package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.stream.Collectors

/** The app drives several trips at once. */
class SideBySideTest {
    @Test
    fun `trips driven at the same time end like trips driven one after the other`() {
        val flat = SampleFlat.build().room
        val map = ClearanceMap.build(flat, Chair.STANDARD)
        val trips = Places.day(Places(flat, Chair.STANDARD, map).find(), flat)
        val alone = trips.map { DryRun(flat, Chair.STANDARD, map).run(it) }
        val shared = DryRun(flat, Chair.STANDARD, map)
        val together = trips.parallelStream().map(shared::run).collect(Collectors.toList())
        assertEquals(alone.map { it.verdict to it.gap }, together.map { it.verdict to it.gap })
        assertEquals(alone.map { it.drive?.poses }, together.map { it.drive?.poses })
    }
}
