package com.opensro.core.nav

import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.WorldCoordinateMath
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

class WorldDataCatalog(
    navIndexJson: String,
    townsJson: String,
    travelJson: String,
    spotsJson: String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    val navAreas: List<NavAreaMeta> = json.decodeFromString(navIndexJson)
    val towns: List<TownInfo> = json.decodeFromString(townsJson)
    val travelTable: TravelTable = json.decodeFromString(travelJson)
    val spots: List<FarmSpot> = parseSpots(spotsJson)

    private val townsByKey: Map<String, TownInfo> = towns.associateBy { it.key.uppercase() }

    private fun parseSpots(raw: String): List<FarmSpot> {
        val arr: JsonArray = json.decodeFromString(raw)
        return arr.mapNotNull { el ->
            val row = el.jsonArray
            if (row.size < 8) return@mapNotNull null
            FarmSpot(
                regionId = row[0].jsonPrimitive.int,
                x = row[1].jsonPrimitive.int.toFloat(),
                y = row[2].jsonPrimitive.int.toFloat(),
                z = row[3].jsonPrimitive.int.toFloat(),
                level = row[4].jsonPrimitive.int,
                minLevel = row[5].jsonPrimitive.int,
                maxLevel = row[6].jsonPrimitive.int,
                spawnCount = row[7].jsonPrimitive.int,
            )
        }
    }

    fun town(key: String): TownInfo? = townsByKey[key.uppercase()]

    fun areaFor(point: WorldPoint): NavAreaMeta? {
        if (WorldCoordinateMath.isDungeon(point.regionId)) return null
        val wx = WorldCoordinateMath.toWorldX(point.regionId, point.x)
        val wz = WorldCoordinateMath.toWorldZ(point.regionId, point.z)
        var best: NavAreaMeta? = null
        var bestInside = false
        for (area in navAreas) {
            if (area.dungeon || area.nodes <= 0) continue
            if (wx < area.minX - ROUTE_PAD || wx > area.maxX + ROUTE_PAD ||
                wz < area.minZ - ROUTE_PAD || wz > area.maxZ + ROUTE_PAD
            ) continue
            val inside = wx >= area.minX && wx <= area.maxX && wz >= area.minZ && wz <= area.maxZ
            if (best == null || (inside && !bestInside) || (inside == bestInside && area.nodes > best.nodes)) {
                best = area
                bestInside = inside
            }
        }
        return best
    }

    fun areaCovering(from: WorldPoint, to: WorldPoint): NavAreaMeta? {
        if (WorldCoordinateMath.isDungeon(from.regionId) || WorldCoordinateMath.isDungeon(to.regionId)) return null
        val ax = WorldCoordinateMath.toWorldX(from.regionId, from.x)
        val az = WorldCoordinateMath.toWorldZ(from.regionId, from.z)
        val bx = WorldCoordinateMath.toWorldX(to.regionId, to.x)
        val bz = WorldCoordinateMath.toWorldZ(to.regionId, to.z)

        fun covers(area: NavAreaMeta, wx: Double, wz: Double): Boolean =
            wx >= area.minX - ROUTE_PAD && wx <= area.maxX + ROUTE_PAD &&
                wz >= area.minZ - ROUTE_PAD && wz <= area.maxZ + ROUTE_PAD

        var best: NavAreaMeta? = null
        for (area in navAreas) {
            if (area.dungeon || area.nodes <= 0) continue
            if (!covers(area, ax, az) || !covers(area, bx, bz)) continue
            if (best == null || area.nodes > best.nodes) {
                best = area
            }
        }
        return best
    }

    fun nearestTown(point: WorldPoint): Pair<TownInfo, Double>? {
        if (towns.isEmpty() || WorldCoordinateMath.isDungeon(point.regionId)) return null
        var bestTown: TownInfo? = null
        var bestDistMeters = Double.POSITIVE_INFINITY
        for (town in towns) {
            val units = WorldCoordinateMath.planarDistance(
                point.regionId, point.x, point.z,
                town.arrival.regionId, town.arrival.x, town.arrival.z,
            )
            val meters = WorldCoordinateMath.toMeters(units)
            if (meters < bestDistMeters) {
                bestDistMeters = meters
                bestTown = town
            }
        }
        return bestTown?.let { it to bestDistMeters }
    }

    fun findSpots(
        targetLevel: Int,
        townKey: String? = null,
        playerPoint: WorldPoint? = null,
        limit: Int = 20,
    ): List<SpotMatch> {
        val level = targetLevel.coerceIn(1, 110)
        val normalizedTown = townKey?.trim()?.takeIf { it.isNotEmpty() && !it.equals("ALL", ignoreCase = true) }

        fun collectWithinMargin(margin: Int): List<SpotMatch> {
            val out = ArrayList<SpotMatch>()
            for (spot in spots) {
                val inBand = level in (spot.minLevel - margin)..(spot.maxLevel + margin)
                if (!inBand) continue
                val spotPoint = WorldPoint(spot.regionId, spot.x, spot.y, spot.z)
                val (nearest, townMeters) = nearestTown(spotPoint) ?: continue
                if (normalizedTown != null && !nearest.key.equals(normalizedTown, ignoreCase = true)) continue
                val playerMeters = playerPoint?.let {
                    val d = WorldCoordinateMath.planarDistance(it, spotPoint)
                    if (d.isFinite()) WorldCoordinateMath.toMeters(d) else null
                }
                out += SpotMatch(
                    spot = spot,
                    nearestTownKey = nearest.key,
                    nearestTownName = nearest.name,
                    distanceFromTownMeters = townMeters,
                    distanceFromPlayerMeters = playerMeters,
                )
            }
            return out
        }

        var candidates = collectWithinMargin(0)
        if (candidates.size < limit.coerceAtMost(6)) {
            candidates = collectWithinMargin(3)
        }

        return candidates
            .sortedWith(
                compareBy<SpotMatch> { abs(it.spot.level - level) }
                    .thenByDescending { it.spot.spawnCount }
                    .thenBy { it.distanceFromPlayerMeters ?: it.distanceFromTownMeters },
            )
            .take(limit)
    }

    companion object {
        private const val ROUTE_PAD = 800.0
    }
}
