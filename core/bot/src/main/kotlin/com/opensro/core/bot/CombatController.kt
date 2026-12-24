package com.opensro.core.bot

import com.opensro.core.world.EntityKind
import com.opensro.core.world.MonsterRarity
import com.opensro.core.world.WorldCoordinateMath
import com.opensro.core.world.WorldEntity
import com.opensro.core.world.WorldState
import com.opensro.core.world.WorldStateStore

class CombatController(
    private val worldStore: WorldStateStore,
) {
    private var lastActionAtMs = 0L
    private var lastBuffCastAtMs = 0L
    private var lastSelectAtMs = 0L
    private var currentSkillIndex = 0
    private val buffNextAllowedAtMs = HashMap<Int, Long>()

    fun reset() {
        lastActionAtMs = 0L
        lastBuffCastAtMs = 0L
        lastSelectAtMs = 0L
        currentSkillIndex = 0
        buffNextAllowedAtMs.clear()
    }

    fun tick(
        state: WorldState,
        config: BotConfig,
        loot: LootController,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ): Long? {
        if (!state.inWorld || !state.local.alive) return null
        val center = config.huntCenterPoint() ?: return null
        val me = state.local.currentPoint(nowMs)

        // Check buffs (every 30s default unless cooldown longer)
        if (nowMs - lastBuffCastAtMs >= 1_200L) {
            for (buffId in config.buffSkillIds) {
                val skill = state.skills.firstOrNull { it.id == buffId && !it.passive } ?: continue
                val readyAt = maxOf(
                    state.skillCooldownsUntilMs[buffId] ?: 0L,
                    buffNextAllowedAtMs[buffId] ?: 0L,
                )
                if (nowMs >= readyAt && state.local.mp >= skill.mpCost) {
                    if (dispatcher.sendSkill(buffId, if (skill.targetRequired) state.local.gid else null)) {
                        lastBuffCastAtMs = nowMs
                        buffNextAllowedAtMs[buffId] = nowMs + maxOf(skill.cooldownMs.toLong(), 30_000L)
                        worldStore.markSkillCast(buffId, skill.cooldownMs, nowMs)
                        return state.confirmedTargetGid
                    }
                }
            }
        }

        // Berserk activation
        if (config.useBerserk && state.local.berserkGauge >= 5 && nowMs - lastActionAtMs >= 1_500L) {
            dispatcher.sendBerserk()
        }

        val target = selectBestMonster(state, config, center, me, nowMs)
        if (target == null) {
            // Between fights: pick up nearby drops if no pickup pet is active
            if (loot.tryCharacterLoot(state, config, dispatcher, nowMs)) {
                return null
            }
            // Return toward hunt center if drifted outside half-radius
            val distToCenter = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, center))
            if (distToCenter.isFinite() && distToCenter > (config.huntRadiusMeters * 0.45) && nowMs - lastActionAtMs >= 900L) {
                dispatcher.sendMove(center.regionId, center.x, center.y, center.z)
                lastActionAtMs = nowMs
            }
            return null
        }

        if (state.confirmedTargetGid != target.gid && state.local.selectedTargetGid != target.gid) {
            if (nowMs - lastSelectAtMs >= 250L) {
                dispatcher.sendSelect(target.gid)
                lastSelectAtMs = nowMs
                worldStore.selectTarget(target.gid)
            }
            return target.gid
        }

        if (nowMs - lastActionAtMs < 420L) return target.gid

        // Cast imbue before attack if learned and off cooldown
        val imbueId = config.imbueSkillId
        if (imbueId != null) {
            val imbueMeta = state.skills.firstOrNull { it.id == imbueId && !it.passive }
            val imbueReadyAt = maxOf(
                state.skillCooldownsUntilMs[imbueId] ?: 0L,
                buffNextAllowedAtMs[imbueId] ?: 0L,
            )
            if (imbueMeta != null && nowMs >= imbueReadyAt && state.local.mp >= imbueMeta.mpCost) {
                if (dispatcher.sendSkill(imbueId, null)) {
                    buffNextAllowedAtMs[imbueId] = nowMs + maxOf(imbueMeta.cooldownMs.toLong(), 8_000L)
                    worldStore.markSkillCast(imbueId, imbueMeta.cooldownMs, nowMs)
                    lastActionAtMs = nowMs
                    return target.gid
                }
            }
        }

        // Try attack skill rotation
        val usableSkills = config.attackSkillIds.filter { id ->
            val meta = state.skills.firstOrNull { it.id == id && !it.passive } ?: return@filter false
            val cdUntil = state.skillCooldownsUntilMs[id] ?: 0L
            nowMs >= cdUntil && state.local.mp >= meta.mpCost
        }
        if (usableSkills.isNotEmpty()) {
            val chosenId = usableSkills[currentSkillIndex % usableSkills.size]
            currentSkillIndex = (currentSkillIndex + 1) % usableSkills.size
            val meta = state.skills.first { it.id == chosenId }
            if (dispatcher.sendSkill(chosenId, if (meta.targetRequired) target.gid else null)) {
                worldStore.markSkillCast(chosenId, meta.cooldownMs.coerceAtLeast(900), nowMs)
                lastActionAtMs = nowMs
                return target.gid
            }
        }

        if (config.useNormalAttackFallback) {
            if (dispatcher.sendAttack(target.gid)) {
                lastActionAtMs = nowMs
            }
        }
        return target.gid
    }

    private fun selectBestMonster(
        state: WorldState,
        config: BotConfig,
        center: com.opensro.core.protocol.WorldPoint,
        me: com.opensro.core.protocol.WorldPoint,
        nowMs: Long,
    ): WorldEntity? {
        val currentTarget = state.confirmedTargetGid?.let { state.entities[it] }
        if (currentTarget != null && isValidMonster(currentTarget, config, center, nowMs)) {
            return currentTarget
        }

        var best: WorldEntity? = null
        var bestScore = Double.POSITIVE_INFINITY
        for (entity in state.entities.values) {
            if (!isValidMonster(entity, config, center, nowMs)) continue
            val pos = entity.currentPoint(nowMs)
            val distMe = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, pos))
            // Slightly prefer damaged mobs finishing cleanly
            val score = if (entity.maxHp > 0 && entity.hp < entity.maxHp) distMe * 0.5 else distMe
            if (score < bestScore) {
                bestScore = score
                best = entity
            }
        }
        return best
    }

    private fun isValidMonster(
        entity: WorldEntity,
        config: BotConfig,
        center: com.opensro.core.protocol.WorldPoint,
        nowMs: Long,
    ): Boolean {
        if (entity.kind != EntityKind.MONSTER || !entity.alive) return false
        if (!config.monsterFilter.matches(entity.name, entity.level)) return false
        val allowedRarity = when (entity.rarity) {
            MonsterRarity.NORMAL -> config.allowNormal
            MonsterRarity.CHAMPION -> config.allowChampion
            MonsterRarity.GIANT -> config.allowGiant
            MonsterRarity.PARTY_NORMAL, MonsterRarity.PARTY_CHAMPION, MonsterRarity.PARTY_GIANT -> config.allowPartyMobs
            MonsterRarity.UNIQUE, MonsterRarity.TITAN, MonsterRarity.ELITE -> config.allowUnique
        }
        if (!allowedRarity) return false
        val pos = entity.currentPoint(nowMs)
        val distCenter = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(center, pos))
        return distCenter.isFinite() && distCenter <= config.huntRadiusMeters.toDouble()
    }
}
