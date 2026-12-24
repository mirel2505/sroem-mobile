package com.opensro.core.nav

import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.WorldCoordinateMath
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NavModuleTest {
    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("app/src/main/assets/$relativePath"),
            File("../app/src/main/assets/$relativePath"),
            File("../../app/src/main/assets/$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate asset $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun `nav01 bin decodes NVL1 graph and AStar computes valid thinned path`() {
        val navBytes = resolveAssetFile("worlddata/nav/nav01.bin").readBytes()
        val graph = NavBinaryDecoder.decode("nav01", navBytes)
        assertTrue(graph.count > 1000, "Expected >1000 nodes, got ${graph.count}")
        assertEquals(graph.count + 1, graph.offsets.size)

        // Pick two nodes connected by BFS (~25 steps apart) so pathfinding is deterministic
        val start = 0
        var goal = start
        val visited = HashSet<Int>().apply { add(start) }
        val queue = ArrayDeque<Int>().apply { add(start) }
        var steps = 0
        while (queue.isNotEmpty() && steps < 40) {
            val cur = queue.removeFirst()
            goal = cur
            steps++
            for (k in graph.offsets[cur] until graph.offsets[cur + 1]) {
                val nb = graph.neighbours[k]
                if (visited.add(nb)) queue.addLast(nb)
            }
        }
        assertTrue(goal != start)

        val path = NavAStar.findNodePath(graph, start, goal)
        assertNotNull(path)
        assertTrue(path.size >= 2)
        assertEquals(start, path.first())
        assertEquals(goal, path.last())

        val waypoints = NavAStar.thinWaypoints(graph, path)
        assertTrue(waypoints.size >= 2)
    }

    @Test
    fun `world data catalog loads all towns nav areas and 1673 spots accurately`() {
        val navIndex = resolveAssetFile("worlddata/nav_index.json").readText()
        val towns = resolveAssetFile("worlddata/towns.json").readText()
        val travel = resolveAssetFile("worlddata/travel.json").readText()
        val spots = resolveAssetFile("worlddata/spots.json").readText()

        val catalog = WorldDataCatalog(navIndex, towns, travel, spots)
        assertEquals(53, catalog.navAreas.size)
        assertEquals(5, catalog.towns.size)
        assertEquals(1673, catalog.spots.size)
        assertTrue(catalog.travelTable.nodes.isNotEmpty())
        assertTrue(catalog.travelTable.links.isNotEmpty())

        // Jangan region check
        val jangan = WorldPoint(regionId = 25000, x = 969f, y = 0f, z = 1369f)
        val nearest = catalog.nearestTown(jangan)
        assertNotNull(nearest)
        assertEquals("CH", nearest.first.key)
        assertEquals("Jangan", nearest.first.name)

        // Lower-level spots query near Jangan for Lv 10
        val matches = catalog.findSpots(targetLevel = 10, townKey = "CH", playerPoint = jangan, limit = 10)
        assertTrue(matches.isNotEmpty())
        assertTrue(matches.all { it.nearestTownKey == "CH" })
        assertTrue(WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(jangan, WorldPoint(matches[0].spot.regionId, matches[0].spot.x, matches[0].spot.y, matches[0].spot.z))) > 10.0)
    }

    @Test
    fun `travel planner plans multi-hop gate route from Jangan to Hotan spot and local nav01 walk`() {
        val navIndex = resolveAssetFile("worlddata/nav_index.json").readText()
        val towns = resolveAssetFile("worlddata/towns.json").readText()
        val travel = resolveAssetFile("worlddata/travel.json").readText()
        val spots = resolveAssetFile("worlddata/spots.json").readText()

        val catalog = WorldDataCatalog(navIndex, towns, travel, spots)
        val navRepo = NavRepository(
            catalog = catalog,
            loader = NavBytesLoader { fileName ->
                runCatching { resolveAssetFile("worlddata/nav/$fileName").readBytes() }.getOrNull()
            },
        )
        val planner = TravelPlanner(catalog, navRepo)

        val jangan = WorldPoint(regionId = 25000, x = 969f, y = 0f, z = 1369f)
        val hotanSpot = catalog.findSpots(targetLevel = 46, townKey = "KT", limit = 1).first().spot
        val hotanDest = WorldPoint(hotanSpot.regionId, hotanSpot.x, hotanSpot.y, hotanSpot.z)

        val crossRegionPlan = planner.planRoute(jangan, hotanDest, availableGold = 100_000L)
        val gates = crossRegionPlan.steps.filterIsInstance<TravelStep.UseGate>()
        assertTrue(gates.size >= 2, "Expected at least 2 portal hops (Jangan -> Donwhang -> Hotan), got ${gates.size}")
        assertTrue(crossRegionPlan.steps.last() is TravelStep.WalkWaypoints)

        // Local nav01 walk check
        val nav01 = navRepo.getGraph(catalog.navAreas.first { it.name == "nav01" })
        assertNotNull(nav01)
        val p1 = NavAStar.nodeToPoint(nav01, 0)
        val p2 = NavAStar.nodeToPoint(nav01, nav01.neighbours[nav01.offsets[0]])
        val localWalk = planner.buildWalkStep(p1, p2, "Local step")
        assertNotNull(localWalk)
        assertTrue(localWalk.waypoints.isNotEmpty())
    }
}
