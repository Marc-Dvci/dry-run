package io.github.marcdvci.dryrun.core

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A route a person could really drive: rolling forward or back, curving, and turning on the spot. */
data class Drive(val poses: List<Pose>, val length: Double, val turns: Double, val changesOfDirection: Int)

/**
 * Searches for a drivable route with hybrid A*: the chair keeps its exact position and heading, and only
 * makes moves a wheelchair makes. [floorGap] is the smallest gap the route may have.
 */
class DrivePlanner(private val map: ClearanceMap, private val floorGap: Double, private val comfort: Double) {

    private class Node(
        val pose: Pose,
        val cost: Double,
        val estimate: Double,
        val parent: Node?,
        val move: Move?,
    )

    private class Move(val advance: Double, val turn: Double) {
        val direction = if (advance > 0) 1 else if (advance < 0) -1 else 0
    }

    private val moves = buildList {
        for (way in listOf(1.0, -1.0)) for (bend in listOf(0.0, 8.0, -8.0, 16.0, -16.0)) {
            add(Move(way * STRIDE, Math.toRadians(bend)))
        }
        add(Move(0.0, Math.toRadians(PIVOT)))
        add(Move(0.0, -Math.toRadians(PIVOT)))
    }

    fun drive(from: Pose, to: List<Pose>, limit: Int = 400_000): Drive? {
        if (to.isEmpty()) return null
        val distance = distancesTo(to)
        val best = HashMap<Long, Double>()
        val open = PriorityQueue<Node>(compareBy { it.estimate })
        val h0 = estimate(distance, from)
        if (h0.isInfinite()) return null
        open.add(Node(from, 0.0, h0, null, null))
        var expanded = 0
        while (open.isNotEmpty() && expanded < limit) {
            val node = open.poll()
            val key = key(node.pose)
            val known = best[key]
            if (known != null && known <= node.cost + 1e-9) continue
            best[key] = node.cost
            expanded++
            if (to.any { arrived(node.pose, it) }) return assemble(node)
            for (move in moves) {
                val next = advance(node.pose, move, 1.0)
                val gap = min(map.sample(next), map.sample(advance(node.pose, move, 0.5)))
                if (gap < floorGap) continue
                val cost = node.cost + price(move, node.move, gap)
                val seen = best[key(next)]
                if (seen != null && seen <= cost) continue
                val rest = estimate(distance, next)
                if (rest.isInfinite()) continue
                open.add(Node(next, cost, cost + rest, node, move))
            }
        }
        return null
    }

    private fun price(move: Move, previous: Move?, gap: Double): Double {
        var c = if (move.direction == 0) TURN_PRICE else abs(move.advance) * if (move.direction < 0) 1.8 else 1.0
        c += abs(move.turn) * if (move.direction == 0) 0.0 else 0.08
        if (previous != null && move.direction != 0 && previous.direction == -move.direction) c += 0.6
        if (previous != null && (move.direction == 0) != (previous.direction == 0)) c += 0.10
        if (previous != null && move.direction == 0 && previous.direction == 0 && move.turn != previous.turn) c += 1.0
        return c + max(0.0, comfort - gap) * 2.0
    }

    private fun advance(p: Pose, m: Move, t: Double): Pose {
        val mid = p.yaw + m.turn * t / 2
        val dir = Pose(0.0, 0.0, mid).forward
        return Pose(p.x + dir.x * m.advance * t, p.z + dir.z * m.advance * t, wrapAngle(p.yaw + m.turn * t))
    }

    private fun key(p: Pose): Long {
        val ix = ((p.x - map.originX) / KEY_CELL).roundToInt().toLong()
        val iz = ((p.z - map.originZ) / KEY_CELL).roundToInt().toLong()
        val h = Math.floorMod((p.yaw / KEY_ANGLE).roundToInt(), (2 * PI / KEY_ANGLE).roundToInt()).toLong()
        return (ix shl 40) or (iz shl 16) or h
    }

    private fun arrived(p: Pose, goal: Pose) =
        p.position.distanceTo(goal.position) < 0.09 && abs(wrapAngle(p.yaw - goal.yaw)) < Math.toRadians(7.0)

    private fun estimate(distance: DoubleArray, p: Pose): Double {
        val ix = ((p.x - map.originX) / map.cell).roundToInt()
        val iz = ((p.z - map.originZ) / map.cell).roundToInt()
        if (ix !in 0 until map.nx || iz !in 0 until map.nz) return Double.POSITIVE_INFINITY
        return distance[iz * map.nx + ix]
    }

    /** Rolling distance to the nearest goal from every cell some heading fits in. */
    private fun distancesTo(goals: List<Pose>): DoubleArray {
        val d = DoubleArray(map.nx * map.nz) { Double.POSITIVE_INFINITY }
        val open = BooleanArray(d.size) { map.bestAt(it % map.nx, it / map.nx) >= floorGap - map.cell }
        val queue = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        for (g in goals) {
            val i = map.nearest(g)
            if (i < 0) continue
            val c = map.izOf(i) * map.nx + map.ixOf(i)
            d[c] = 0.0
            queue.add(0.0 to c)
        }
        while (queue.isNotEmpty()) {
            val (cost, c) = queue.poll()
            if (cost > d[c]) continue
            val x = c % map.nx
            val z = c / map.nx
            for (dz in -1..1) for (dx in -1..1) {
                if (dx == 0 && dz == 0) continue
                val nx = x + dx
                val nz = z + dz
                if (nx !in 0 until map.nx || nz !in 0 until map.nz) continue
                val n = nz * map.nx + nx
                if (!open[n]) continue
                val next = cost + map.cell * if (dx != 0 && dz != 0) SQRT2 else 1.0
                if (next < d[n] - 1e-12) {
                    d[n] = next
                    queue.add(next to n)
                }
            }
        }
        return d
    }

    private fun assemble(end: Node): Drive {
        val chain = generateSequence(end) { it.parent }.toList().reversed()
        val poses = ArrayList<Pose>()
        poses.add(chain.first().pose)
        var length = 0.0
        var turned = 0.0
        var changes = 0
        var lastWay = 0
        for (i in 1 until chain.size) {
            val move = chain[i].move!!
            val from = chain[i - 1].pose
            for (k in 1..SUBSTEPS) poses.add(advance(from, move, k.toDouble() / SUBSTEPS))
            length += abs(move.advance)
            if (move.direction == 0) turned += abs(move.turn)
            if (move.direction != 0) {
                if (lastWay != 0 && move.direction != lastWay) changes++
                lastWay = move.direction
            }
        }
        return Drive(poses, length, turned, changes)
    }

    private companion object {
        const val STRIDE = 0.10
        const val PIVOT = 7.5
        const val TURN_PRICE = 0.09
        const val KEY_CELL = 0.05
        const val SUBSTEPS = 4
        const val SQRT2 = 1.4142135623730951
        val KEY_ANGLE = Math.toRadians(5.0)
    }
}
