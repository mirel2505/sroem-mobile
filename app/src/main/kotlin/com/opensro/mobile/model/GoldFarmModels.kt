package com.opensro.mobile.model

data class BotLiveStatus(
    val inWorld: Boolean = false,
    val charName: String = "",
    val level: Int = 0,
    val gold: String = "0",
    val sessionGold: String = "0",
    val freeBag: Int = 0,
    val running: Boolean = false,
    val walking: Boolean = false,
    val inTownTrip: Boolean = false,
    val mode: String = "idle",
    val targetName: String = "",
    val currentTown: String = "",
    val homeTown: String = "",
    val huntInclude: String = "",
    val huntExclude: String = "",
    val levelMin: Int = 0,
    val levelMax: Int = 0,
    val hasSpot: Boolean = false,
    val spotSummary: String = "No spot saved",
    val stateText: String = "Idle",
)

data class NearbyMobInfo(
    val name: String,
    val level: Int,
    val count: Int,
    val minDistM: Int,
    val regionId: Int,
    val x: Int,
    val y: Int,
    val z: Int,
    val included: Boolean,
    val excluded: Boolean,
)

data class FarmSpotInfo(
    val regionId: Int,
    val x: Int,
    val y: Int,
    val z: Int,
    val level: Int,
    val minLevel: Int,
    val maxLevel: Int,
    val spawns: Int,
    val townKey: String,
    val townName: String,
    val distM: Int,
)

enum class FarmTownOption(
    val townKey: String,
    val label: String,
) {
    ANY("", "Any"),
    JANGAN("CH", "Jangan"),
    DONWHANG("WC", "Donwhang"),
    HOTAN("KT", "Hotan"),
    CONSTANTINOPLE("EU", "Const."),
    SAMARKAND("CA", "Samarkand"),
}

/** One monster from the server's spawn atlas. */
data class MonsterInfo(
    val id: Int,
    val name: String,
    val level: Int,
    val spawns: Int,
)

/** One spawn area of the chosen monster, best first. [teleport] is empty when the character walks. */
data class MonsterArea(
    val index: Int,
    val spawns: Int,
    val otherSpawns: Int,
    val danger: Int,
    val purityPct: Int,
    val distM: Int,
    val radius: Int,
    val town: String,
    val teleport: String,
)

data class MonsterAtlasState(
    val ready: Boolean = false,
    val loading: Boolean = false,
    val error: String = "",
    val count: Int = 0,
    val hunting: String = "",
)

data class BotActionFeedback(
    val ok: Boolean,
    val message: String,
)
