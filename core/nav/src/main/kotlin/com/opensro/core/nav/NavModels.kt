package com.opensro.core.nav

import kotlinx.serialization.Serializable

@Serializable
data class NavAreaMeta(
    val name: String,
    val file: String,
    val minX: Double,
    val maxX: Double,
    val minZ: Double,
    val maxZ: Double,
    val nodes: Int,
    val cell: Double,
    val dungeon: Boolean,
    val rev: String = "",
)

@Serializable
data class NpcAnchor(
    val refObjId: Int = 0,
    val regionId: Int,
    val x: Float,
    val y: Float,
    val z: Float,
)

@Serializable
data class TownServices(
    val storage: NpcAnchor? = null,
    val vendor: NpcAnchor? = null,
    val smith: NpcAnchor? = null,
    val trade: NpcAnchor? = null,
    val gate: NpcAnchor? = null,
)

@Serializable
data class TownInfo(
    val key: String,
    val name: String,
    val arrival: NpcAnchor,
    val services: TownServices = TownServices(),
)

@Serializable
data class TravelNode(
    val id: Int,
    val refObjId: Int,
    val name: String = "",
    val regionId: Int? = null,
    val x: Float? = null,
    val y: Float? = null,
    val z: Float? = null,
)

@Serializable
data class TravelTable(
    val nodes: List<TravelNode> = emptyList(),
    val links: List<List<Int>> = emptyList(),
)

data class FarmSpot(
    val regionId: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val level: Int,
    val minLevel: Int,
    val maxLevel: Int,
    val spawnCount: Int,
)

data class SpotMatch(
    val spot: FarmSpot,
    val nearestTownKey: String,
    val nearestTownName: String,
    val distanceFromTownMeters: Double,
    val distanceFromPlayerMeters: Double?,
)

class NavGraph(
    val name: String,
    val dungeon: Boolean,
    val count: Int,
    val x: IntArray,
    val z: IntArray,
    val y: ShortArray,
    val offsets: IntArray,
    val neighbours: IntArray,
)
