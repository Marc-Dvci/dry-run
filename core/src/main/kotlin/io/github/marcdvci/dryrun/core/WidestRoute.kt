package io.github.marcdvci.dryrun.core

/**
 * Finds the widest way through a [ClearanceMap]: the route whose narrowest moment is as wide as possible.
 *
 * A chair that can roll and turn on the spot can follow any connected set of free poses (it is small-time
 * controllable), so whether it can get from A to B is a question of connectivity. Grid points are opened
 * from the widest gap to the tightest; the gap at the moment A and B join is the answer, and it says by
 * how many centimetres a route fails when there is none.
 *
 * A home has millions of grid points, so what is sorted once is shared: several trips can be asked about at the same
 * time, and each takes only the memory of its own search.
 */
class WidestRoute(private val map: ClearanceMap) {
    private val order = IntArray(map.size)
    private val starts: IntArray

    init {
        // Counting sort by clearance, half a centimetre per bin, widest first.
        val count = IntArray(BINS + 1)
        for (i in 0 until map.size) count[bin(map[i]) + 1]++
        for (b in 0 until BINS) count[b + 1] += count[b]
        starts = count.copyOf()
        val next = count.copyOf()
        for (i in 0 until map.size) order[next[bin(map[i])]++] = i
    }

    private fun bin(clearance: Float): Int =
        ((ClearanceMap.CAP - clearance) / STEP).toInt().coerceIn(0, BINS - 1)

    /** The grid points opened so far, as groups that are joined. */
    private class Joined(size: Int) {
        private val parent = IntArray(size) { CLOSED }

        fun isOpen(a: Int) = parent[a] != CLOSED

        fun open(a: Int) {
            parent[a] = a
        }

        fun find(a: Int): Int {
            var r = a
            while (parent[r] != r) r = parent[r]
            var c = a
            while (parent[c] != r) {
                val n = parent[c]
                parent[c] = r
                c = n
            }
            return r
        }

        fun join(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) if (ra < rb) parent[rb] = ra else parent[ra] = rb
        }
    }

    /** Grid points still to visit. It grows with the search, which reaches a small part of the map at a time. */
    private class Pending {
        private var items = IntArray(1 shl 12)
        private var size = 0

        val isEmpty
            get() = size == 0

        fun add(i: Int) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = i
        }

        fun take() = items[--size]
    }

    private inline fun neighbours(i: Int, visit: (Int) -> Unit) {
        val h = map.headingOf(i)
        val ix = map.ixOf(i)
        val iz = map.izOf(i)
        if (ix > 0) visit(i - 1)
        if (ix < map.nx - 1) visit(i + 1)
        if (iz > 0) visit(i - map.nx)
        if (iz < map.nz - 1) visit(i + map.nx)
        visit(map.index((h + 1) % map.headings, ix, iz))
        visit(map.index((h + map.headings - 1) % map.headings, ix, iz))
    }

    /** The gap of the widest route from [from] to the nearest of [to], and where it is tightest. */
    fun between(from: Int, to: Collection<Int>): Widest? {
        if (from < 0 || to.isEmpty()) return null
        val goals = to.filter { it >= 0 }.distinct()
        if (goals.isEmpty()) return null
        val joined = Joined(map.size)
        for (b in 0 until BINS) {
            for (k in starts[b] until starts[b + 1]) {
                val i = order[k]
                joined.open(i)
                neighbours(i) { n -> if (joined.isOpen(n)) joined.join(i, n) }
            }
            if (!joined.isOpen(from)) continue
            val root = joined.find(from)
            val reached = goals.filter { joined.isOpen(it) && joined.find(it) == root }
            if (reached.isNotEmpty()) return Widest(ClearanceMap.CAP - (b + 1) * STEP, reached)
        }
        return null
    }

    /** Every grid point that can be reached from [from] while keeping at least [gap]. */
    fun reachable(from: Int, gap: Double): BooleanArray {
        val seen = BooleanArray(map.size)
        if (from < 0 || map[from] < gap) return seen
        val pending = Pending()
        pending.add(from)
        seen[from] = true
        while (!pending.isEmpty) {
            neighbours(pending.take()) { n ->
                if (!seen[n] && map[n] >= gap) {
                    seen[n] = true
                    pending.add(n)
                }
            }
        }
        return seen
    }

    /**
     * The shortest chain of grid points from [from] to one of [goals] that keeps at least [gap]. It may slide
     * sideways, so it is not a drive, but it runs through the very spot that is too narrow.
     */
    fun trace(from: Int, goals: List<Int>, gap: Double): List<Pose> {
        val back = IntArray(map.size) { CLOSED }
        val queue = IntArray(map.size)
        var head = 0
        var tail = 0
        val ends = goals.toHashSet()
        queue[tail++] = from
        back[from] = from
        while (head < tail) {
            val i = queue[head++]
            if (i in ends) {
                return generateSequence(i) { back[it].takeIf { p -> p != it } }.map(map::pose).toList().asReversed()
            }
            neighbours(i) { n ->
                if (back[n] == CLOSED && map[n] >= gap) {
                    back[n] = i
                    queue[tail++] = n
                }
            }
        }
        return emptyList()
    }

    /** [gap] is a lower bound, correct to half a centimetre on this grid. */
    data class Widest(val gap: Double, val goals: List<Int>)

    private companion object {
        const val CLOSED = -1
        const val STEP = 0.005
        const val BINS = 260
    }
}
