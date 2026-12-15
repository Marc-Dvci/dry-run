package io.github.marcdvci.dryrun.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.math.PI
import kotlin.math.abs

class CareBedTest {
    private val room = RoomBuilder(SampleFlat.scan().filterNot { it.label == "BED" }).build("No bed")!!.room
    private val chair = Chair.STANDARD

    @Test
    fun `it has the size of a home care bed, 36 by 88 inches`() {
        val bed = CareBed.at(Pose(0.0, 0.0, 0.0))
        assertEquals(36 * 0.0254, bed.hull.maxX - bed.hull.minX, 0.01)
        assertEquals(88 * 0.0254, bed.hull.maxZ - bed.hull.minZ, 0.01)
    }

    @ParameterizedTest
    @ValueSource(doubles = [0.0, PI / 2, PI, -PI / 2, 0.3])
    fun `where it stands can be read back from its shape, also after a slide`(yaw: Double) {
        val bed = CareBed.at(Pose(1.0, 2.0, yaw)).moved(Vec2(0.5, -0.25))
        val pose = CareBed.poseOf(bed)
        assertEquals(1.5, pose.x, 1e-6)
        assertEquals(1.75, pose.z, 1e-6)
        assertEquals(0.0, wrapAngle(pose.yaw - yaw), 1e-6)
    }

    @Test
    fun `every spot has the head against a wall and is clear of the doors`() {
        val spots = BedSpots(room, chair).find()
        assertTrue(spots.isNotEmpty())
        for (s in spots) {
            val bed = CareBed.at(s)
            assertTrue(room.accepts(bed)) { "$s overlaps something" }
            val head = s.position - s.forward * (CareBed.LENGTH / 2)
            val wall = room.obstacles.filter { it.kind == Kind.WALL }.flatMap { it.slabs }.flatMap { it.parts }.minOf { it.signedDistance(head) }
            assertTrue(minOf(wall, distanceToOutline(head, room.floor)) < 0.03) { "$s stands off the wall" }
            for (door in room.obstacles.filter { it.kind == Kind.DOOR }) assertTrue(bed.gapTo(door) >= 1.1)
        }
    }

    @Test
    fun `the chair fits beside the bed at every spot`() {
        for (s in BedSpots(room, chair).find()) {
            val with = room.plus(CareBed.at(s))
            val place = Places(with, chair, ClearanceMap.build(with, chair)).find().first { it.name == "Hospital bed" }
            assertTrue(place.poses.any { clearance(chair, it, with) > 0 }) { "No way to sit down beside the bed at $s" }
        }
    }

    @Test
    fun `nobody stands inside the bed`() {
        val eye = Vec2(1.7, 1.4)
        for (s in BedSpots(room, chair, eye = eye).find()) assertTrue(CareBed.at(s).hull.signedDistance(eye) > 0.8)
    }

    @Test
    fun `a room with no free stretch of wall gets no bed`() {
        val closet = Room("Closet", listOf(Vec2(0.0, 0.0), Vec2(1.8, 0.0), Vec2(1.8, 1.8), Vec2(0.0, 1.8)), emptyList())
        assertTrue(BedSpots(closet, chair, eye = Vec2(5.0, 5.0)).find().isEmpty())
    }

    @Test
    fun `one sits down on the side of a bed, not on its foot`() {
        val bed = CareBed.at(Pose(0.0, 0.0, 0.0))
        val hall = Room("Hall", ConvexPolygon.rectangle(Vec2.ZERO, 8.0, 8.0).points, listOf(bed))
        val poses = Places(hall, chair, ClearanceMap.build(hall, chair)).find().single().poses
        assertTrue(poses.isNotEmpty())
        for (p in poses) assertTrue(abs(p.x) > CareBed.WIDTH / 2 && abs(p.z) < CareBed.LENGTH / 2) { "$p is not beside the bed" }
    }

    @Test
    fun `a fix slides the bed and never takes it away`() {
        val bed = CareBed.at(Pose(0.0, 0.0, PI / 2))
        // The bed lies across a corridor and leaves 60 cm at its foot.
        val corridor = Room("Corridor", ConvexPolygon.rectangle(Vec2(0.0, 0.0), 3.44, 8.0).points, listOf(bed))
        val ends = listOf(-3.0, 3.0).mapIndexed { i, z -> Place("end$i", "End $i", listOf(Pose(0.0, z, 0.0), Pose(0.0, z, PI))) }
        val result = DryRun(corridor, chair).run(Trip(ends[0], ends[1]))
        assertEquals(Verdict.STUCK, result.verdict)
        val change = Advisor(corridor, chair).advise(result)?.change
        assertTrue(change is Change.Move) { "Expected a slide, got $change" }
        val none = Advisor(corridor, chair, stays = setOf(CareBed.ID)).advise(result)?.change
        assertTrue(none !is Change.Move && none !is Change.Remove) { "The bed was to stay, got $none" }
    }
}
