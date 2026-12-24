package com.opensro.core.world

import com.opensro.core.protocol.TransportPhase
import com.opensro.core.protocol.WorldPoint

enum class EntityKind {
    LOCAL_PLAYER,
    PLAYER,
    MONSTER,
    NPC,
    COS,
    GROUND_ITEM,
    TELEPORT,
    STRUCTURE,
    ;

    companion object {
        fun fromWire(kind: String): EntityKind = when (kind) {
            "local-player" -> LOCAL_PLAYER
            "player" -> PLAYER
            "monster" -> MONSTER
            "npc" -> NPC
            "cos" -> COS
            "ground-item" -> GROUND_ITEM
            "teleport" -> TELEPORT
            "structure" -> STRUCTURE
            else -> STRUCTURE
        }
    }
}

enum class MonsterRarity(val label: String) {
    NORMAL("Normal"),
    CHAMPION("Champion"),
    UNIQUE("Unique"),
    GIANT("Giant"),
    TITAN("Titan"),
    ELITE("Elite"),
    PARTY_NORMAL("Party"),
    PARTY_CHAMPION("Party Champion"),
    PARTY_GIANT("Party Giant"),
    ;

    companion object {
        fun fromCode(code: Int): MonsterRarity = when (code) {
            1 -> CHAMPION
            2 -> UNIQUE
            3 -> GIANT
            4 -> TITAN
            5 -> ELITE
            16 -> PARTY_NORMAL
            17 -> PARTY_CHAMPION
            20 -> PARTY_GIANT
            else -> NORMAL
        }
    }
}

data class ActiveMotion(
    val from: WorldPoint,
    val to: WorldPoint?,
    val speedPerSec: Float,
    val startedAtMs: Long,
    val directionHeading: Int? = null,
)

data class WorldEntity(
    val gid: Long,
    val refObjId: Int,
    val kind: EntityKind,
    val name: String,
    val level: Int,
    val hp: Long,
    val maxHp: Long,
    val point: WorldPoint,
    val walkSpeed: Float = 20f,
    val runSpeed: Float = 50f,
    val alive: Boolean = true,
    val movementMode: Int = 1,
    val statusByte: Int = 0,
    val rarity: MonsterRarity = MonsterRarity.NORMAL,
    val ownerName: String? = null,
    val ownerGid: Long? = null,
    val goldAmount: Long = 0L,
    val typeFlags: Int = 0,
    val motion: ActiveMotion? = null,
) {
    fun currentPoint(nowMs: Long): WorldPoint {
        val m = motion ?: return point
        val dest = m.to ?: return point
        return WorldCoordinateMath.interpolatePoint(m.from, dest, m.speedPerSec, m.startedAtMs, nowMs)
    }

    val hpFraction: Float
        get() = if (maxHp > 0L) (hp.toFloat() / maxHp.toFloat()).coerceIn(0f, 1f) else 1f
}

data class InventoryEntry(
    val slot: Int,
    val refObjId: Int,
    val typeFlags: Int,
    val name: String,
    val codename: String,
    val quantity: Int,
    val plus: Int,
    val durability: Long,
    val summonState: Int? = null,
    val summonName: String? = null,
)

data class LearnedSkillEntry(
    val id: Int,
    val group: Int,
    val level: Int,
    val name: String,
    val cooldownMs: Int,
    val mpCost: Int,
    val targetRequired: Boolean,
    val passive: Boolean,
    val basicAttack: Boolean,
)

data class ChatEntry(
    val timestampMs: Long,
    val channel: Int,
    val sender: String,
    val text: String,
) {
    val channelLabel: String
        get() = when (channel) {
            1 -> "All"
            2 -> "PM"
            3 -> "GM"
            4 -> "Party"
            5 -> "Guild"
            6 -> "Global"
            7 -> "Notice"
            11 -> "Union"
            20 -> "Stall"
            else -> "Sys"
        }
}

data class LogEntry(
    val timestampMs: Long,
    val level: String,
    val message: String,
)

data class NearbyMonsterSummary(
    val name: String,
    val refObjId: Int,
    val level: Int,
    val count: Int,
    val minDistanceMeters: Double,
    val closestGid: Long,
)

data class LocalPlayerState(
    val gid: Long = 0L,
    val name: String = "",
    val level: Int = 1,
    val maxLevel: Int = 110,
    val hp: Long = 0L,
    val maxHp: Long = 0L,
    val mp: Long = 0L,
    val maxMp: Long = 0L,
    val gold: Long = 0L,
    val experience: String = "0",
    val skillPoints: Long = 0L,
    val statPoints: Int = 0,
    val berserkGauge: Int = 0,
    val walkSpeed: Float = 20f,
    val runSpeed: Float = 50f,
    val point: WorldPoint = WorldPoint(regionId = 25000, x = 969f, y = 0f, z = 1369f),
    val alive: Boolean = true,
    val movementMode: Int = 1,
    val abnormal: Long = 0L,
    val selectedTargetGid: Long? = null,
    val motion: ActiveMotion? = null,
) {
    fun currentPoint(nowMs: Long): WorldPoint {
        val m = motion ?: return point
        val dest = m.to ?: return point
        return WorldCoordinateMath.interpolatePoint(m.from, dest, m.speedPerSec, m.startedAtMs, nowMs)
    }

    val hpFraction: Float
        get() = if (maxHp > 0L) (hp.toFloat() / maxHp.toFloat()).coerceIn(0f, 1f) else 0f

    val mpFraction: Float
        get() = if (maxMp > 0L) (mp.toFloat() / maxMp.toFloat()).coerceIn(0f, 1f) else 0f
}

data class SessionDiagnostics(
    val connectedSinceMs: Long = 0L,
    val framesReceived: Long = 0L,
    val streamPosition: Long = 0L,
    val lastPingMs: Long? = null,
    val kills: Int = 0,
    val sessionGoldDelta: Long = 0L,
    val initialGold: Long? = null,
    val decodeWarnings: Int = 0,
)

data class CosPetState(
    val gid: Long,
    val refObjId: Int,
    val band: Int,
    val name: String,
    val hp: Long,
    val mp: Long,
    val satiety: Int,
    val alive: Boolean,
    val inventorySlot: Int?,
) {
    val isPickupPet: Boolean get() = band == 4
    val isAttackPet: Boolean get() = band == 3
}

data class ShopOfferEntry(
    val tab: Int,
    val slot: Int,
    val refObjId: Int,
    val name: String,
    val price: Long,
    val maxStack: Int,
)

data class OpenShopState(
    val npcGid: Long,
    val npcName: String,
    val offers: List<ShopOfferEntry>,
)

data class StorageRoomState(
    val capacity: Int,
    val occupiedSlots: Set<Int>,
) {
    fun firstFreeSlot(): Int? = (0 until capacity).firstOrNull { !occupiedSlots.contains(it) }
}

data class WorldState(
    val phase: TransportPhase = TransportPhase.DISCONNECTED,
    val phaseDetail: String = "Idle",
    val local: LocalPlayerState = LocalPlayerState(),
    val entities: Map<Long, WorldEntity> = emptyMap(),
    val inventory: List<InventoryEntry> = emptyList(),
    val inventoryCapacity: Int = 45,
    val equipmentCount: Int = 13,
    val skills: List<LearnedSkillEntry> = emptyList(),
    val cosPets: Map<Long, CosPetState> = emptyMap(),
    val openShop: OpenShopState? = null,
    val storage: StorageRoomState? = null,
    val confirmedTargetGid: Long? = null,
    val skillCooldownsUntilMs: Map<Int, Long> = emptyMap(),
    val potionCooldownsUntilMs: Map<Int, Long> = emptyMap(),
    val chat: List<ChatEntry> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val diagnostics: SessionDiagnostics = SessionDiagnostics(),
) {
    val inWorld: Boolean
        get() = phase == TransportPhase.IN_WORLD || phase == TransportPhase.LOADING_WORLD

    val freeBagSlots: Int
        get() {
            val occupiedBagSlots = inventory.count { it.slot >= equipmentCount }
            val totalBagSlots = (inventoryCapacity - equipmentCount).coerceAtLeast(0)
            return (totalBagSlots - occupiedBagSlots).coerceAtLeast(0)
        }

    fun firstFreeBagSlot(): Int? {
        val used = inventory.map { it.slot }.toHashSet()
        return (equipmentCount until inventoryCapacity).firstOrNull { !used.contains(it) }
    }
}
