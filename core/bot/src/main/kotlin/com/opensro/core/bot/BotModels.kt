package com.opensro.core.bot

import com.opensro.core.nav.SpotMatch
import com.opensro.core.protocol.WorldPoint
import kotlinx.serialization.Serializable

enum class BotMode(val label: String) {
    IDLE("Idle"),
    HUNTING("Hunting"),
    WALKING_TO_SPOT("Walking to Spot"),
    TOWN_TRIP("Town Trip"),
}

enum class TownStage(val label: String) {
    NONE(""),
    RETURNING("Returning to Town"),
    SELL_REPAIR_WALK("Walking to Smith"),
    SELL_REPAIR_OPEN("Opening Smith"),
    SELL_REPAIR_EXEC("Selling & Repairing"),
    STORAGE_WALK("Walking to Storage"),
    STORAGE_OPEN("Opening Storage"),
    STORAGE_DEPOSIT("Storing Valuables"),
    VENDOR_WALK("Walking to Vendor"),
    VENDOR_OPEN("Opening Vendor"),
    VENDOR_BUY("Restocking Supplies"),
    DONE("Town Done"),
}

@Serializable
data class MonsterFilter(
    val includeNames: Set<String> = emptySet(),
    val excludeNames: Set<String> = emptySet(),
    val minLevel: Int = 1,
    val maxLevel: Int = 110,
) {
    fun matches(name: String, level: Int): Boolean {
        val norm = name.trim().lowercase()
        if (excludeNames.any { it.equals(norm, ignoreCase = true) }) return false
        if (level < minLevel || level > maxLevel) return false
        if (includeNames.isNotEmpty()) {
            return includeNames.any { it.equals(norm, ignoreCase = true) }
        }
        return true
    }

    val isEmpty: Boolean
        get() = includeNames.isEmpty() && excludeNames.isEmpty() && minLevel == 1 && maxLevel == 110
}

@Serializable
data class BotConfig(
    val targetFarmLevel: Int = 20,
    val attackSkillIds: List<Int> = emptyList(),
    val buffSkillIds: List<Int> = emptyList(),
    val imbueSkillId: Int? = null,
    val useNormalAttackFallback: Boolean = true,
    val useBerserk: Boolean = true,
    val huntRadiusMeters: Int = 55,
    val huntCenterRegionId: Int? = null,
    val huntCenterX: Float = 0f,
    val huntCenterY: Float = 0f,
    val huntCenterZ: Float = 0f,
    val monsterFilter: MonsterFilter = MonsterFilter(),
    val allowNormal: Boolean = true,
    val allowChampion: Boolean = true,
    val allowGiant: Boolean = true,
    val allowPartyMobs: Boolean = false,
    val allowUnique: Boolean = false,
    val autoPotions: Boolean = true,
    val hpThresholdPct: Int = 65,
    val mpThresholdPct: Int = 45,
    val vigorThresholdPct: Int = 35,
    val autoPillAbnormal: Boolean = true,
    val autoRevive: Boolean = true,
    val autoLoot: Boolean = true,
    val preferPickupPet: Boolean = true,
    val lootGold: Boolean = true,
    val lootEquipment: Boolean = true,
    val lootAlchemy: Boolean = true,
    val lootPotions: Boolean = false,
    val lootOther: Boolean = true,
    val autoTownTrip: Boolean = true,
    val homeTownKey: String? = null,
    val sellOrdinaryGear: Boolean = true,
    val storeSoxAndElixirs: Boolean = true,
    val repairEquipment: Boolean = true,
    val targetHpPotions: Int = 150,
    val targetMpPotions: Int = 150,
    val targetReturnScrolls: Int = 5,
    val minFreeBagSlots: Int = 3,
    val minHpPotions: Int = 15,
    val minMpPotions: Int = 15,
    val autoReconnect: Boolean = true,
) {
    fun huntCenterPoint(): WorldPoint? {
        val reg = huntCenterRegionId ?: return null
        return WorldPoint(regionId = reg, x = huntCenterX, y = huntCenterY, z = huntCenterZ)
    }

    fun withHuntCenter(point: WorldPoint?): BotConfig = if (point == null) {
        copy(huntCenterRegionId = null)
    } else {
        copy(huntCenterRegionId = point.regionId, huntCenterX = point.x, huntCenterY = point.y, huntCenterZ = point.z)
    }
}

data class BotRuntimeState(
    val mode: BotMode = BotMode.IDLE,
    val townStage: TownStage = TownStage.NONE,
    val statusText: String = "Idle",
    val config: BotConfig = BotConfig(),
    val selectedSpot: SpotMatch? = null,
    val activeRoutePreview: List<WorldPoint> = emptyList(),
    val activeTargetGid: Long? = null,
    val resumeModeAfterReconnect: BotMode? = null,
)
