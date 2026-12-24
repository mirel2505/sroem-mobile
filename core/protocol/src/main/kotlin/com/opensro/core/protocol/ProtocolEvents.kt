package com.opensro.core.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class WorldPoint(
    val regionId: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val heading: Int = 0,
)

data class DecodedInventoryItem(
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

data class DecodedEntity(
    val gid: Long,
    val refObjId: Int,
    val kind: String,
    val name: String,
    val level: Int,
    val maxHp: Long,
    val point: WorldPoint,
    val walkSpeed: Float = 20f,
    val runSpeed: Float = 50f,
    val lifeState: Int = 1,
    val movementMode: Int = 1,
    val statusByte: Int = 0,
    val rarity: Int = 0,
    val ownerName: String? = null,
    val ownerGid: Long? = null,
    val goldAmount: Long = 0L,
    val typeFlags: Int = 0,
    val movingDestination: WorldPoint? = null,
)

data class DecodedShopOffer(
    val tab: Int,
    val slot: Int,
    val refObjId: Int,
    val name: String,
    val price: Long,
    val maxStack: Int,
)

data class DecodedMovement(
    val gid: Long,
    val kind: String, // "destination", "direction", "keep"
    val from: WorldPoint?,
    val to: WorldPoint?,
    val heading: Int?,
)

data class DecodedVitals(
    val gid: Long,
    val sourceFlags: Int,
    val hp: Long? = null,
    val mp: Long? = null,
    val satiety: Int? = null,
    val abnormal: Long? = null,
)

data class DecodedBootstrap(
    val characterName: String,
    val localModelRef: Int,
    val startPoint: WorldPoint,
    val walkSpeed: Float,
    val runSpeed: Float,
    val level: Int,
    val maxLevel: Int,
    val hp: Long,
    val mp: Long,
    val maxHp: Long,
    val maxMp: Long,
    val gold: Long,
    val experience: String,
    val skillPoints: Long,
    val statPoints: Int,
    val berserkGauge: Int,
    val inventorySlotCount: Int,
    val equipmentSlotCount: Int,
    val learnedSkillIds: List<Int>,
    val skillsCatalog: Map<Int, RefSkillDto>,
    val itemsCatalog: Map<Int, RefItemDto>,
    val objectsCatalog: Map<Int, RefObjDto>,
    val items: List<DecodedInventoryItem>,
)

enum class TransportPhase {
    DISCONNECTED,
    CONNECTING_TRANSPORT,
    ENTERING_WORLD,
    LOADING_REFERENCES,
    LOADING_WORLD,
    IN_WORLD,
    RECONNECTING,
}

sealed class ProtocolEvent {
    data class PhaseChanged(val phase: TransportPhase, val detail: String = "") : ProtocolEvent()
    data class BootstrapLoaded(val bootstrap: DecodedBootstrap) : ProtocolEvent()
    data class LocalLatched(val gid: Long, val serverClock: Long) : ProtocolEvent()
    data class WorldReset(val keepPlayer: Boolean) : ProtocolEvent()
    data class EntitySpawned(val entity: DecodedEntity) : ProtocolEvent()
    data class EntitiesBatch(val spawns: List<DecodedEntity>, val despawns: List<Long>) : ProtocolEvent()
    data class EntityDespawned(val gid: Long) : ProtocolEvent()
    data class VitalsChanged(val vitals: DecodedVitals) : ProtocolEvent()
    data class StateRefreshed(val gid: Long, val channel: Int, val value: Int) : ProtocolEvent()
    data class MovementUpdated(val movement: DecodedMovement) : ProtocolEvent()
    data class PositionCorrected(val gid: Long, val point: WorldPoint, val hardReset: Boolean) : ProtocolEvent()
    data class SpeedUpdated(val gid: Long, val walkSpeed: Float, val runSpeed: Float) : ProtocolEvent()
    data class PointsUpdated(
        val gold: Long? = null,
        val skillPoints: Long? = null,
        val statPoints: Int? = null,
        val notify: Boolean = false,
    ) : ProtocolEvent()
    data class LevelUp(val gid: Long) : ProtocolEvent()
    data class ChatReceived(val channel: Int, val sender: String, val senderGid: Long?, val text: String) : ProtocolEvent()
    data class ItemUseAnswered(val ok: Boolean, val slot: Int, val remainingQuantity: Int, val typeFlags: Int) : ProtocolEvent()
    data class InventorySlotUpdated(val slot: Int, val item: DecodedInventoryItem?) : ProtocolEvent()
    data class InventoryItemSold(val bagSlot: Int, val quantity: Int) : ProtocolEvent()
    data class InventorySlotsMoved(val srcSlot: Int, val dstSlot: Int, val quantity: Int) : ProtocolEvent()
    data class StorageDeposited(val bagSlot: Int, val storageSlot: Int) : ProtocolEvent()
    data class DurabilityUpdated(val slot: Int, val durability: Int) : ProtocolEvent()
    data class AmmoUpdated(val quantity: Int) : ProtocolEvent()
    data class TargetSelected(val ok: Boolean, val gid: Long, val hp: Long? = null) : ProtocolEvent()
    data class SkillCastAnswered(val ok: Boolean, val skillId: Int?, val casterGid: Long?, val targetGid: Long?) : ProtocolEvent()
    data class CosRecordCreated(
        val gid: Long,
        val refObjId: Int,
        val band: Int,
        val name: String,
        val hp: Long,
        val mp: Long,
        val satiety: Int,
        val dead: Boolean,
        val inventorySlot: Int?,
    ) : ProtocolEvent()
    data class ShopCatalogLoaded(val npcGid: Long, val npcName: String, val offers: List<DecodedShopOffer>) : ProtocolEvent()
    data class ShopItemsDelivered(val items: List<DecodedInventoryItem>) : ProtocolEvent()
    data class StorageLoaded(val capacity: Int, val occupiedSlots: Set<Int>) : ProtocolEvent()
    data class PingMeasured(val rttMs: Long) : ProtocolEvent()
    data class FrameObserved(val opcode: Int, val byteSize: Int, val streamPosition: Long) : ProtocolEvent()
    data class Warning(val message: String) : ProtocolEvent()
    data class Disconnected(val reason: String, val canResume: Boolean) : ProtocolEvent()
}

internal fun jsonLongOrZero(el: kotlinx.serialization.json.JsonElement?): Long {
    val prim = el as? JsonPrimitive ?: return 0L
    return prim.contentOrNull?.toLongOrNull() ?: 0L
}

internal fun jsonStringOrZero(el: kotlinx.serialization.json.JsonElement?): String {
    val prim = el as? JsonPrimitive ?: return "0"
    return prim.contentOrNull ?: "0"
}
