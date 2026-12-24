package com.opensro.core.nav

import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.WorldCoordinateMath
import java.util.PriorityQueue
import kotlin.math.ceil

sealed class TravelStep {
    data class WalkWaypoints(
        val waypoints: List<WorldPoint>,
        val areaName: String?,
        val label: String,
    ) : TravelStep()

    data class UseGate(
        val gateRefObjId: Int,
        val gatePoint: WorldPoint,
        val targetNodeId: Int,
        val costGold: Long,
        val label: String,
    ) : TravelStep()
}

data class TravelPlan(
    val destination: WorldPoint,
    val steps: List<TravelStep>,
    val estimatedMeters: Double,
)

private data class ResolvedNode(
    val id: Int,
    val refObjId: Int,
    val name: String,
    val point: WorldPoint,
)

class TravelPlanner(
    private val catalog: WorldDataCatalog,
    private val navRepo: NavRepository,
) {
    private val resolvedNodes: Map<Int, ResolvedNode>
    private val adjacency: Map<Int, List<Pair<Int, Long>>>

    init {
        val gateByRef = HashMap<Int, WorldPoint>()
        for (town in catalog.towns) {
            town.services.gate?.let { g ->
                if (g.refObjId != 0) {
                    gateByRef[g.refObjId] = WorldPoint(g.regionId, g.x, g.y, g.z)
                }
            }
        }
        val nodesMap = HashMap<Int, ResolvedNode>()
        for (node in catalog.travelTable.nodes) {
            val pt = if (node.regionId != null && node.x != null && node.z != null) {
                WorldPoint(node.regionId, node.x, node.y ?: 0f, node.z)
            } else {
                gateByRef[node.refObjId]
            }
            if (pt != null) {
                nodesMap[node.id] = ResolvedNode(node.id, node.refObjId, node.name, pt)
            }
        }
        resolvedNodes = nodesMap

        val adj = HashMap<Int, MutableList<Pair<Int, Long>>>()
        for (link in catalog.travelTable.links) {
            if (link.size < 3) continue
            val from = link[0]
            val to = link[1]
            val cost = link[2].toLong()
            if (nodesMap.containsKey(from) && nodesMap.containsKey(to)) {
                adj.getOrPut(from) { mutableListOf() }.add(to to cost)
            }
        }
        adjacency = adj
    }

    fun planRoute(
        from: WorldPoint,
        to: WorldPoint,
        availableGold: Long = Long.MAX_VALUE,
    ): TravelPlan {
        val directDistUnits = WorldCoordinateMath.planarDistance(from, to)
        val directMeters = WorldCoordinateMath.toMeters(directDistUnits)

        val gateChain = if (directMeters > 850.0) {
            findBestGateChain(from, to, availableGold)
        } else {
            null
        }

        if (gateChain != null && gateChain.totalWalkMeters + 350.0 < directMeters) {
            val steps = mutableListOf<TravelStep>()
            var cursor = from
            for (hop in gateChain.hops) {
                val walkStep = buildWalkStep(cursor, hop.from.point, "Walk to Gate")
                if (walkStep != null) steps += walkStep
                steps += TravelStep.UseGate(
                    gateRefObjId = hop.from.refObjId,
                    gatePoint = hop.from.point,
                    targetNodeId = hop.to.id,
                    costGold = hop.costGold,
                    label = "Teleport to ${townLabelFor(hop.to.point)}",
                )
                cursor = hop.to.point
            }
            val finalWalk = buildWalkStep(cursor, to, "Walk to Hunting Spot")
            if (finalWalk != null) steps += finalWalk
            return TravelPlan(
                destination = to,
                steps = steps,
                estimatedMeters = gateChain.totalWalkMeters,
            )
        }

        val walk = buildWalkStep(from, to, "Walk to Destination")
        return TravelPlan(
            destination = to,
            steps = listOfNotNull(walk),
            estimatedMeters = directMeters,
        )
    }

    fun buildWalkStep(from: WorldPoint, to: WorldPoint, label: String): TravelStep.WalkWaypoints? {
        val distMeters = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(from, to))
        if (!distMeters.isFinite() || distMeters < 1.5) return null

        val area = catalog.areaCovering(from, to)
        if (area != null) {
            val graph = navRepo.getGraph(area)
            if (graph != null) {
                val fx = WorldCoordinateMath.toWorldX(from.regionId, from.x)
                val fz = WorldCoordinateMath.toWorldZ(from.regionId, from.z)
                val tx = WorldCoordinateMath.toWorldX(to.regionId, to.x)
                val tz = WorldCoordinateMath.toWorldZ(to.regionId, to.z)
                val startNode = NavAStar.nearestNode(graph, fx, fz, maxRadius = 3000.0)
                val goalNode = NavAStar.nearestNode(graph, tx, tz, maxRadius = 3000.0)
                if (startNode != null && goalNode != null) {
                    val path = NavAStar.findNodePath(graph, startNode, goalNode, navRepo.bannedEdgesFor(area.name))
                    if (path != null) {
                        val thinned = NavAStar.thinWaypoints(graph, path).toMutableList()
                        if (thinned.isEmpty() || WorldCoordinateMath.planarDistance(thinned.last(), to) > 25.0) {
                            thinned += to
                        }
                        return TravelStep.WalkWaypoints(waypoints = thinned, areaName = area.name, label = label)
                    }
                }
            }
        }

        // Chunked outdoor line fallback (max ~280 units per move command)
        val (dx, dz) = WorldCoordinateMath.worldDelta(from, to)
        if (dx.isNaN() || dz.isNaN()) return null
        val totalUnits = kotlin.math.hypot(dx, dz)
        val segments = ceil(totalUnits / 280.0).toInt().coerceIn(1, 80)
        val startWx = WorldCoordinateMath.toWorldX(from.regionId, from.x)
        val startWz = WorldCoordinateMath.toWorldZ(from.regionId, from.z)
        val pts = ArrayList<WorldPoint>(segments)
        for (i in 1..segments) {
            val t = i.toDouble() / segments
            val pt = if (WorldCoordinateMath.isDungeon(from.regionId)) {
                from.copy(x = (startWx + dx * t).toFloat(), z = (startWz + dz * t).toFloat())
            } else {
                WorldCoordinateMath.toWorldPoint(
                    worldX = startWx + dx * t,
                    worldZ = startWz + dz * t,
                    y = to.y,
                )
            }
            pts += pt
        }
        return TravelStep.WalkWaypoints(waypoints = pts, areaName = null, label = label)
    }

    private fun townLabelFor(point: WorldPoint): String =
        catalog.nearestTown(point)?.first?.name ?: "Region ${point.regionId}"

    private data class GateHop(val from: ResolvedNode, val to: ResolvedNode, val costGold: Long)
    private data class GateChain(val hops: List<GateHop>, val totalWalkMeters: Double)

    private fun findBestGateChain(from: WorldPoint, to: WorldPoint, availableGold: Long): GateChain? {
        val startNodes = resolvedNodes.values
            .map { it to WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(from, it.point)) }
            .filter { it.second <= 1400.0 }
            .sortedBy { it.second }
            .take(4)
        if (startNodes.isEmpty()) return null

        // Dijkstra over travel links bounded by remaining gold and minimizing walk meters
        data class State(val nodeId: Int, val goldSpent: Long, val scoreMeters: Double)
        val pq = PriorityQueue<State>(compareBy { it.scoreMeters })
        val bestScore = HashMap<Int, Double>()
        val parent = HashMap<Int, Pair<Int, Long>>()

        for ((node, distM) in startNodes) {
            bestScore[node.id] = distM
            pq.add(State(node.id, 0L, distM))
        }

        while (pq.isNotEmpty()) {
            val cur = pq.poll()
            if (cur.scoreMeters > (bestScore[cur.nodeId] ?: Double.POSITIVE_INFINITY)) continue
            for ((nextId, cost) in adjacency[cur.nodeId].orEmpty()) {
                val nextGold = cur.goldSpent + cost
                if (nextGold > availableGold) continue
                // Add small 25m overhead per portal hop so unnecessary chained warps aren't picked
                val nextScore = cur.scoreMeters + 25.0
                if (nextScore < (bestScore[nextId] ?: Double.POSITIVE_INFINITY)) {
                    bestScore[nextId] = nextScore
                    parent[nextId] = cur.nodeId to cost
                    pq.add(State(nextId, nextGold, nextScore))
                }
            }
        }

        var bestEndId: Int? = null
        var bestTotalMeters = Double.POSITIVE_INFINITY
        for ((nodeId, walkToGate) in bestScore) {
            if (!parent.containsKey(nodeId)) continue
            val node = resolvedNodes[nodeId] ?: continue
            val walkAfter = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(node.point, to))
            val total = walkToGate + walkAfter
            if (total < bestTotalMeters) {
                bestTotalMeters = total
                bestEndId = nodeId
            }
        }
        val endId = bestEndId ?: return null

        val hops = ArrayList<GateHop>()
        var curId = endId
        while (true) {
            val edge = parent[curId] ?: break
            val prevNode = resolvedNodes[edge.first] ?: break
            val nextNode = resolvedNodes[curId] ?: break
            hops += GateHop(from = prevNode, to = nextNode, costGold = edge.second)
            curId = edge.first
        }
        hops.reverse()
        return if (hops.isEmpty()) null else GateChain(hops = hops, totalWalkMeters = bestTotalMeters)
    }
}
