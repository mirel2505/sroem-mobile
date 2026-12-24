package com.opensro.core.bot

import com.opensro.core.world.WorldState
import com.opensro.core.world.WorldStateStore

class SurvivalController(
    private val worldStore: WorldStateStore,
) {
    private var deadSinceMs: Long? = null
    private var lastRebirthSentAtMs = 0L
    private var lastPotionSentAtMs = 0L

    fun reset() {
        deadSinceMs = null
        lastRebirthSentAtMs = 0L
        lastPotionSentAtMs = 0L
    }

    fun tick(
        state: WorldState,
        config: BotConfig,
        botActive: Boolean,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ) {
        if (!state.inWorld) return
        val local = state.local

        if (!local.alive) {
            if (deadSinceMs == null) deadSinceMs = nowMs
            val elapsedDead = nowMs - (deadSinceMs ?: nowMs)
            if (botActive && config.autoRevive && elapsedDead >= 2_000L && nowMs - lastRebirthSentAtMs >= 3_500L) {
                if (dispatcher.sendRebirth(1)) {
                    lastRebirthSentAtMs = nowMs
                    worldStore.appendLog("BOT", "Reviving at return point...")
                }
            }
            return
        } else {
            deadSinceMs = null
        }

        if (!config.autoPotions || nowMs - lastPotionSentAtMs < 350L) return

        // Abnormal pill
        if (config.autoPillAbnormal && local.abnormal != 0L && ready(state, 4, nowMs)) {
            val pill = state.inventory.firstOrNull { it.slot >= state.equipmentCount && ItemClassifier.isPill(it) }
            if (pill != null && dispatcher.sendItemUse(pill.slot, pill.typeFlags)) {
                lastPotionSentAtMs = nowMs
                worldStore.markPotionUsed(4, 2_000L, nowMs)
                return
            }
        }

        // Vigor when HP and MP are both below vigor threshold
        if (local.maxHp > 0L && local.maxMp > 0L) {
            val hpPct = (local.hp * 100L / local.maxHp).toInt()
            val mpPct = (local.mp * 100L / local.maxMp).toInt()

            if (hpPct <= config.vigorThresholdPct && ready(state, 3, nowMs)) {
                val vigor = state.inventory.firstOrNull { it.slot >= state.equipmentCount && ItemClassifier.isVigorPotion(it) }
                if (vigor != null && dispatcher.sendItemUse(vigor.slot, vigor.typeFlags)) {
                    lastPotionSentAtMs = nowMs
                    worldStore.markPotionUsed(3, 1_200L, nowMs)
                    return
                }
            }

            if (hpPct <= config.hpThresholdPct && ready(state, 1, nowMs)) {
                val hpPot = state.inventory.firstOrNull { it.slot >= state.equipmentCount && ItemClassifier.isHpPotion(it) }
                if (hpPot != null && dispatcher.sendItemUse(hpPot.slot, hpPot.typeFlags)) {
                    lastPotionSentAtMs = nowMs
                    worldStore.markPotionUsed(1, 1_200L, nowMs)
                    return
                }
            }

            if (mpPct <= config.mpThresholdPct && ready(state, 2, nowMs)) {
                val mpPot = state.inventory.firstOrNull { it.slot >= state.equipmentCount && ItemClassifier.isMpPotion(it) }
                if (mpPot != null && dispatcher.sendItemUse(mpPot.slot, mpPot.typeFlags)) {
                    lastPotionSentAtMs = nowMs
                    worldStore.markPotionUsed(2, 1_200L, nowMs)
                    return
                }
            }
        }
    }

    private fun ready(state: WorldState, category: Int, nowMs: Long): Boolean =
        (state.potionCooldownsUntilMs[category] ?: 0L) <= nowMs
}
