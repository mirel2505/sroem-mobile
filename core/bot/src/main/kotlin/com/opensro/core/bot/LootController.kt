package com.opensro.core.bot

import com.opensro.core.world.EntityKind
import com.opensro.core.world.WorldCoordinateMath
import com.opensro.core.world.WorldEntity
import com.opensro.core.world.WorldState

class LootController {
    private val lastPetAttemptByItem = HashMap<Long, Long>()
    private var lastPetCommandAtMs = 0L
    private var lastCharPickupAtMs = 0L

    fun reset() {
        lastPetAttemptByItem.clear()
        lastPetCommandAtMs = 0L
        lastCharPickupAtMs = 0L
    }

    fun tickPetLoot(
        state: WorldState,
        config: BotConfig,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ): Boolean {
        if (!config.autoLoot || !config.preferPickupPet || !state.local.alive) return false
        val pet = state.cosPets.values.firstOrNull { it.isPickupPet && it.alive } ?: return false
        if (nowMs - lastPetCommandAtMs < 550L) return false

        val drop = findBestDrop(state, config, maxRangeMeters = 30.0, nowMs = nowMs) { gid ->
            val last = lastPetAttemptByItem[gid]
            last == null || nowMs - last >= 4_000L
        } ?: return false

        if (dispatcher.sendCosPickup(pet.gid, drop.gid)) {
            lastPetCommandAtMs = nowMs
            lastPetAttemptByItem[drop.gid] = nowMs
            pruneAttempts(state)
            return true
        }
        return false
    }

    fun tryCharacterLoot(
        state: WorldState,
        config: BotConfig,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ): Boolean {
        if (!config.autoLoot || !state.local.alive) return false
        if (config.preferPickupPet && state.cosPets.values.any { it.isPickupPet && it.alive }) return false
        if (nowMs - lastCharPickupAtMs < 650L) return false

        val drop = findBestDrop(state, config, maxRangeMeters = 18.0, nowMs = nowMs) { gid ->
            val last = lastPetAttemptByItem[gid]
            last == null || nowMs - last >= 3_000L
        } ?: return false

        if (dispatcher.sendPickup(drop.gid)) {
            lastCharPickupAtMs = nowMs
            lastPetAttemptByItem[drop.gid] = nowMs
            return true
        }
        return false
    }

    private fun findBestDrop(
        state: WorldState,
        config: BotConfig,
        maxRangeMeters: Double,
        nowMs: Long,
        eligible: (Long) -> Boolean,
    ): WorldEntity? {
        val me = state.local.currentPoint(nowMs)
        val noBagRoom = state.freeBagSlots <= 0
        var best: WorldEntity? = null
        var bestDist = maxRangeMeters
        for (entity in state.entities.values) {
            if (entity.kind != EntityKind.GROUND_ITEM) continue
            if (!ItemClassifier.matchesLootRules(entity.typeFlags, entity.goldAmount, config)) continue
            if (noBagRoom && entity.goldAmount <= 0L) continue
            if (!eligible(entity.gid)) continue
            val distM = WorldCoordinateMath.toMeters(
                WorldCoordinateMath.planarDistance(me, entity.currentPoint(nowMs)),
            )
            if (distM <= bestDist) {
                bestDist = distM
                best = entity
            }
        }
        return best
    }

    private fun pruneAttempts(state: WorldState) {
        if (lastPetAttemptByItem.size > 200) {
            lastPetAttemptByItem.keys.retainAll(state.entities.keys)
        }
    }
}
