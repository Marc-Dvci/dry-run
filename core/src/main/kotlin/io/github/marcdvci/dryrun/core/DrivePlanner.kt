package io.github.marcdvci.dryrun.core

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
class DrivePlanner(
    private val map: ClearanceMap,
    private val floorGap: Double,
    private val comfort: Double,
    private val greed: Double = GREED,
) {

    private class Move(val advance: Double, val turn: Double) {
        val way = if (advance > 0) 1 else if (advance < 0) -1 else 0
    }

    private val moves =
        buildList {
                for (way in listOf(1.0, -1.0)) for (bend in listOf(0.0, 5.0, -5.0, 14.0, -14.0)) {
                    add(Move(way * STRIDE, Math.toRadians(bend)))
                }
                add(Move(0.0, Math.toRadians(PIVOT)))
                add(Move(0.0, -Math.toRadians(PIVOT)))
            }
            .toTypedArray()

    // Search nodes, kept in plain arrays: a search visits a few hundred thousand of them.
    private var capacity = 1 shl 14
    private var count = 0
    private var xs = DoubleArray(capacity)
    private var zs = DoubleArray(capacity)
    private var yaws = DoubleArray(capacity)
    private var costs = FloatArray(capacity)
    private var parents = IntArray(capacity)
    private var cameBy = ByteArray(capacity)
    private val heap = Heap()

    fun drive(from: Pose, to: List<Pose>, limit: Int = 250_000): Drive? {
        if (to.isEmpty()) return null
        val distance = distancesTo(to)
        val start = estimate(distance, from)
        if (start.isInfinite()) return null
        val best = FloatArray(map.size) { Float.MAX_VALUE }
        count = 0
        heap.clear()
        heap.push(add(from, 0f, -1, -1), start.toFloat())
        var expanded = 0
        while (heap.size > 0 && expanded < limit) {
            val node = heap.pop()
            val pose = pose(node)
            val cost = costs[node]
            val key = map.nearest(pose)
            if (key < 0 || best[key] <= cost) continue
            best[key] = cost
            expanded++
            if (to.any { arrived(pose, it) }) return assemble(node)
            val previous = if (cameBy[node] < 0) null else moves[cameBy[node].toInt()]
            for (m in moves.indices) {
                val move = moves[m]
                val next = advance(pose, move, 1.0)
                val gap = min(map.sample(next), map.sample(advance(pose, move, 0.5)))
                if (gap < floorGap) continue
                val total = cost + price(move, previous, gap).toFloat()
                val there = map.nearest(next)
                if (there < 0 || best[there] <= total) continue
                val rest = estimate(distance, next)
                if (rest.isInfinite()) continue
                heap.push(add(next, total, node, m), total + (greed * rest).toFloat())
            }
        }
        return null
    }

    private fun pose(node: Int) = Pose(xs[node], zs[node], yaws[node])

    private fun add(pose: Pose, cost: Float, parent: Int, move: Int): Int {
        if (count == capacity) {
            capacity *= 2
            xs = xs.copyOf(capacity)
            zs = zs.copyOf(capacity)
            yaws = yaws.copyOf(capacity)
            costs = costs.copyOf(capacity)
            parents = parents.copyOf(capacity)
            cameBy = cameBy.copyOf(capacity)
        }
        xs[count] = pose.x
        zs[count] = pose.z
        yaws[count] = pose.yaw
        costs[count] = cost
        parents[count] = parent
        cameBy[count] = move.toByte()
        return count++
    }

    private fun price(move: Move, previous: Move?, gap: Double): Double {
        var c = if (move.way == 0) TURN_PRICE else abs(move.advance) * if (move.way < 0) BACKWARDS else 1.0
        if (move.way != 0) c += abs(move.turn) * 0.08
        if (previous != null) {
            if (move.way != 0 && previous.way == -move.way) c += 0.6
            if ((move.way == 0) != (previous.way == 0)) c += 0.10
            if (move.way == 0 && previous.way == 0 && move.turn != previous.turn) c += 1.0
            // Steering that changes all the time is tiring, and it looks it.
            if (move.way != 0 && previous.way != 0) c += abs(move.turn - previous.turn) * 0.10
        }
        return c + max(0.0, comfort - gap) * 2.0
    }

    private fun advance(p: Pose, m: Move, t: Double): Pose {
        val mid = p.yaw + m.turn * t / 2
        val roll = m.advance * t
        return Pose(p.x - kotlin.math.sin(mid) * roll, p.z - kotlin.math.cos(mid) * roll, wrapAngle(p.yaw + m.turn * t))
    }

    private fun arrived(p: Pose, goal: Pose) =
        p.position.distanceTo(goal.position) < 0.09 && abs(wrapAngle(p.yaw - goal.yaw)) < Math.toRadians(7.0)

    private fun estimate(distance: FloatArray, p: Pose): Double {
        val ix = ((p.x - map.originX) / map.cell).roundToInt()
        val iz = ((p.z - map.originZ) / map.cell).roundToInt()
        if (ix !in 0 until map.nx || iz !in 0 until map.nz) return Double.POSITIVE_INFINITY
        return distance[iz * map.nx + ix].toDouble()
    }

    /** Rolling distance to the nearest goal from every cell some heading fits in. */
    private fun distancesTo(goals: List<Pose>): FloatArray {
        val d = FloatArray(map.nx * map.nz) { Float.POSITIVE_INFINITY }
        val open = BooleanArray(d.size) { map.bestAt(it % map.nx, it / map.nx) >= floorGap - map.cell }
        val queue = Heap()
        for (g in goals) {
            val i = map.nearest(g)
            if (i < 0) continue
            val c = map.izOf(i) * map.nx + map.ixOf(i)
            d[c] = 0f
            queue.push(c, 0f)
        }
        while (queue.size > 0) {
            val cost = queue.topKey()
            val c = queue.pop()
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
                val next = cost + (map.cell * if (dx != 0 && dz != 0) SQRT2 else 1.0).toFloat()
                if (next < d[n] - 1e-6f) {
                    d[n] = next
                    queue.push(n, next)
                }
            }
        }
        return d
    }

    private fun assemble(end: Int): Drive {
        val chain = generateSequence(end) { parents[it].takeIf { p -> p >= 0 } }.toList().reversed()
        val out = ArrayList<Pose>()
        out.add(pose(chain.first()))
        var length = 0.0
        var turned = 0.0
        var changes = 0
        var lastWay = 0
        for (i in 1 until chain.size) {
            val move = moves[cameBy[chain[i]].toInt()]
            val from = pose(chain[i - 1])
            for (k in 1..SUBSTEPS) out.add(advance(from, move, k.toDouble() / SUBSTEPS))
            length += abs(move.advance)
            if (move.way == 0) turned += abs(move.turn)
            if (move.way != 0) {
                if (lastWay != 0 && move.way != lastWay) changes++
                lastWay = move.way
            }
        }
        return Drive(out, length, turned, changes)
    }

    /** A binary heap of integers ordered by a float key. */
    private class Heap {
        private var items = IntArray(1024)
        private var keys = FloatArray(1024)
        var size = 0
            private set

        fun clear() {
            size = 0
        }

        fun topKey() = keys[0]

        fun push(item: Int, key: Float) {
            if (size == items.size) {
                items = items.copyOf(size * 2)
                keys = keys.copyOf(size * 2)
            }
            var i = size++
            while (i > 0) {
                val up = (i - 1) / 2
                if (keys[up] <= key) break
                items[i] = items[up]
                keys[i] = keys[up]
                i = up
            }
            items[i] = item
            keys[i] = key
        }

        fun pop(): Int {
            val top = items[0]
            val item = items[--size]
            val key = keys[size]
            var i = 0
            while (true) {
                var down = 2 * i + 1
                if (down >= size) break
                if (down + 1 < size && keys[down + 1] < keys[down]) down++
                if (keys[down] >= key) break
                items[i] = items[down]
                keys[i] = keys[down]
                i = down
            }
            items[i] = item
            keys[i] = key
            return top
        }
    }

    private companion object {
        const val STRIDE = 0.10
        const val PIVOT = 7.5
        const val TURN_PRICE = 0.09

        /** Nobody likes to reverse: a metre backwards costs as much as three ahead. */
        const val BACKWARDS = 3.0

        /** Above 1, the search heads for the goal sooner and accepts a route a little longer than the best. */
        const val GREED = 1.12
        const val SUBSTEPS = 4
        const val SQRT2 = 1.4142135623730951
    }
}
