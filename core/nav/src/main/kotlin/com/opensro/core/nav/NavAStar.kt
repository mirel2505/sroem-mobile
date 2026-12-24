package com.opensro.core.nav

import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.WorldCoordinateMath
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

object NavAStar {
    private const val MAX_VISITED = 150_000
    private const val WAYPOINT_SPACING = 150.0
    private const val MAX_SEGMENT = 450.0

    fun nearestNode(graph: NavGraph, worldX: Double, worldZ: Double, maxRadius: Double = 3000.0): Int? {
        var best = -1
        var bestDistSq = maxRadius * maxRadius
        for (i in 0 until graph.count) {
            val dx = graph.x[i] - worldX
            val dz = graph.z[i] - worldZ
            val d2 = dx * dx + dz * dz
            if (d2 < bestDistSq) {
                bestDistSq = d2
                best = i
            }
        }
        return if (best >= 0) best else null
    }

    fun findNodePath(
        graph: NavGraph,
        startNode: Int,
        goalNode: Int,
        bannedEdges: Set<Long> = emptySet(),
    ): IntArray? {
        if (startNode !in 0 until graph.count || goalNode !in 0 until graph.count) return null
        if (startNode == goalNode) return intArrayOf(startNode)

        val count = graph.count
        val gScore = DoubleArray(count) { Double.POSITIVE_INFINITY }
        val cameFrom = IntArray(count) { -1 }
        val closed = BooleanArray(count)

        val heapNodes = IntArray(min(count, 65_536).coerceAtLeast(1024))
        val heapF = DoubleArray(heapNodes.size)
        var heapSize = 0
        var hNodes = heapNodes
        var hScores = heapF

        fun heuristic(node: Int): Double =
            hypot((graph.x[node] - graph.x[goalNode]).toDouble(), (graph.z[node] - graph.z[goalNode]).toDouble())

        fun push(node: Int, f: Double) {
            if (heapSize >= hNodes.size) {
                hNodes = hNodes.copyOf(hNodes.size * 2)
                hScores = hScores.copyOf(hScores.size * 2)
            }
            var i = heapSize++
            hNodes[i] = node
            hScores[i] = f
            while (i > 0) {
                val p = (i - 1) ushr 1
                if (hScores[p] <= hScores[i]) break
                val tn = hNodes[p]; hNodes[p] = hNodes[i]; hNodes[i] = tn
                val tf = hScores[p]; hScores[p] = hScores[i]; hScores[i] = tf
                i = p
            }
        }

        fun pop(): Int {
            val top = hNodes[0]
            heapSize--
            if (heapSize > 0) {
                hNodes[0] = hNodes[heapSize]
                hScores[0] = hScores[heapSize]
                var i = 0
                while (true) {
                    val left = i * 2 + 1
                    val right = left + 1
                    var best = i
                    if (left < heapSize && hScores[left] < hScores[best]) best = left
                    if (right < heapSize && hScores[right] < hScores[best]) best = right
                    if (best == i) break
                    val tn = hNodes[i]; hNodes[i] = hNodes[best]; hNodes[best] = tn
                    val tf = hScores[i]; hScores[i] = hScores[best]; hScores[best] = tf
                    i = best
                }
            }
            return top
        }

        gScore[startNode] = 0.0
        push(startNode, heuristic(startNode))
        var visited = 0

        while (heapSize > 0 && visited < MAX_VISITED) {
            val current = pop()
            if (closed[current]) continue
            closed[current] = true
            visited++
            if (current == goalNode) {
                val rev = ArrayList<Int>()
                var cur = goalNode
                while (cur >= 0) {
                    rev.add(cur)
                    cur = cameFrom[cur]
                }
                rev.reverse()
                return rev.toIntArray()
            }
            val startArc = graph.offsets[current]
            val endArc = graph.offsets[current + 1]
            for (k in startArc until endArc) {
                val next = graph.neighbours[k]
                if (closed[next]) continue
                if (bannedEdges.isNotEmpty() && bannedEdges.contains(edgeKey(current, next))) continue
                val stepXZ = hypot((graph.x[next] - graph.x[current]).toDouble(), (graph.z[next] - graph.z[current]).toDouble())
                val stepY = min(abs(graph.y[next] - graph.y[current]), 200) * 0.25
                val tentative = gScore[current] + stepXZ + stepY
                if (tentative < gScore[next]) {
                    gScore[next] = tentative
                    cameFrom[next] = current
                    push(next, tentative + heuristic(next))
                }
            }
        }
        return null
    }

    fun thinWaypoints(graph: NavGraph, nodePath: IntArray): List<WorldPoint> {
        if (nodePath.isEmpty()) return emptyList()
        val points = ArrayList<WorldPoint>(nodePath.size / 2 + 2)
        var lastKeptIdx = nodePath[0]
        points += nodeToPoint(graph, lastKeptIdx)
        for (i in 1 until nodePath.size - 1) {
            val idx = nodePath[i]
            val dist = hypot((graph.x[idx] - graph.x[lastKeptIdx]).toDouble(), (graph.z[idx] - graph.z[lastKeptIdx]).toDouble())
            if (dist >= WAYPOINT_SPACING && dist <= MAX_SEGMENT || i == nodePath.size - 1) {
                points += nodeToPoint(graph, idx)
                lastKeptIdx = idx
            } else if (dist > MAX_SEGMENT) {
                val prev = nodePath[i - 1]
                points += nodeToPoint(graph, prev)
                lastKeptIdx = prev
            }
        }
        if (nodePath.size > 1) {
            points += nodeToPoint(graph, nodePath.last())
        }
        return points
    }

    fun nodeToPoint(graph: NavGraph, node: Int): WorldPoint =
        WorldCoordinateMath.toWorldPoint(
            worldX = graph.x[node].toDouble(),
            worldZ = graph.z[node].toDouble(),
            y = graph.y[node].toFloat(),
        )

    fun edgeKey(a: Int, b: Int): Long {
        val lo = minOf(a, b).toLong() and 0xFFFFFFFFL
        val hi = maxOf(a, b).toLong() and 0xFFFFFFFFL
        return (hi shl 32) or lo
    }
}
