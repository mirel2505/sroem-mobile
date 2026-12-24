package com.opensro.core.bot

import com.opensro.core.nav.NpcAnchor
import com.opensro.core.nav.TownInfo
import com.opensro.core.nav.TravelPlanner
import com.opensro.core.nav.WorldDataCatalog
import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.EntityKind
import com.opensro.core.world.WorldCoordinateMath
import com.opensro.core.world.WorldState
import com.opensro.core.world.WorldStateStore

class TownTripController(
    private val catalog: WorldDataCatalog,
    private val planner: TravelPlanner,
    private val nav: NavigationController,
    private val worldStore: WorldStateStore,
) {
    var stage: TownStage = TownStage.NONE
        private set

    private var stageEnteredAtMs = 0L
    private var lastActionAtMs = 0L
    private var townKey: String? = null
    private var buyRetryCount = 0

    fun reset() {
        stage = TownStage.NONE
        stageEnteredAtMs = 0L
        lastActionAtMs = 0L
        townKey = null
        buyRetryCount = 0
    }

    fun start(state: WorldState, config: BotConfig, nowMs: Long) {
        val me = state.local.currentPoint(nowMs)
        val resolvedKey = config.homeTownKey?.takeIf { catalog.town(it) != null }
            ?: config.huntCenterPoint()?.let { catalog.nearestTown(it)?.first?.key }
            ?: catalog.nearestTown(me)?.first?.key
            ?: "CH"
        townKey = resolvedKey
        stage = TownStage.RETURNING
        stageEnteredAtMs = nowMs
        lastActionAtMs = 0L
        buyRetryCount = 0
        worldStore.appendLog("BOT", "Starting town trip (${catalog.town(resolvedKey)?.name ?: resolvedKey})")
    }

    /**
     * Returns true when town trip completes and caller should walk back to huntCenter.
     */
    fun tick(
        state: WorldState,
        config: BotConfig,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ): Boolean {
        if (!state.inWorld || !state.local.alive) return false
        val town = townKey?.let { catalog.town(it) }
            ?: catalog.towns.firstOrNull()
            ?: run {
                stage = TownStage.DONE
                return true
            }
        val me = state.local.currentPoint(nowMs)

        when (stage) {
            TownStage.NONE -> return false
            TownStage.RETURNING -> handleReturning(state, town, me, dispatcher, nowMs)
            TownStage.SELL_REPAIR_WALK -> {
                val anchor = town.services.smith ?: return advanceTo(TownStage.STORAGE_WALK, nowMs)
                if (!config.sellOrdinaryGear && !config.repairEquipment) {
                    return advanceTo(TownStage.STORAGE_WALK, nowMs)
                }
                if (walkTowardAnchor(me, anchor, dispatcher, nowMs, toleranceMeters = 5.0)) {
                    advanceTo(TownStage.SELL_REPAIR_OPEN, nowMs)
                }
            }
            TownStage.SELL_REPAIR_OPEN -> {
                val anchor = town.services.smith ?: return advanceTo(TownStage.STORAGE_WALK, nowMs)
                val npc = findNpc(state, anchor, me)
                if (npc == null) {
                    if (nowMs - stageEnteredAtMs > 8_000L) advanceTo(TownStage.STORAGE_WALK, nowMs)
                    return false
                }
                if (state.openShop?.npcGid == npc.gid) {
                    advanceTo(TownStage.SELL_REPAIR_EXEC, nowMs)
                } else if (nowMs - lastActionAtMs >= 1_500L) {
                    dispatcher.sendSelect(npc.gid)
                    dispatcher.sendNpcOpenShop(npc.gid)
                    lastActionAtMs = nowMs
                } else if (nowMs - stageEnteredAtMs > 10_000L) {
                    advanceTo(TownStage.STORAGE_WALK, nowMs)
                }
            }
            TownStage.SELL_REPAIR_EXEC -> {
                val npcGid = state.openShop?.npcGid ?: return advanceTo(TownStage.STORAGE_WALK, nowMs)
                val toSell = if (config.sellOrdinaryGear) {
                    state.inventory.firstOrNull { ItemClassifier.isSellableOrdinaryGear(it, state.equipmentCount) }
                } else {
                    null
                }
                if (toSell != null) {
                    if (nowMs - lastActionAtMs >= 450L) {
                        dispatcher.sendShopSell(npcGid, toSell.slot, toSell.quantity)
                        lastActionAtMs = nowMs
                        worldStore.appendLog("BOT", "Sold ${toSell.name}")
                    }
                    if (nowMs - stageEnteredAtMs > 25_000L) advanceTo(TownStage.STORAGE_WALK, nowMs)
                } else {
                    if (config.repairEquipment) {
                        dispatcher.sendRepairAll(npcGid)
                    }
                    advanceTo(TownStage.STORAGE_WALK, nowMs)
                }
            }
            TownStage.STORAGE_WALK -> {
                val anchor = town.services.storage ?: return advanceTo(TownStage.VENDOR_WALK, nowMs)
                val toStore = findNextStorableItem(state, config)
                if (toStore == null) {
                    return advanceTo(TownStage.VENDOR_WALK, nowMs)
                }
                if (walkTowardAnchor(me, anchor, dispatcher, nowMs, toleranceMeters = 5.0)) {
                    advanceTo(TownStage.STORAGE_OPEN, nowMs)
                }
            }
            TownStage.STORAGE_OPEN -> {
                val anchor = town.services.storage ?: return advanceTo(TownStage.VENDOR_WALK, nowMs)
                val npc = findNpc(state, anchor, me)
                if (npc == null) {
                    if (nowMs - stageEnteredAtMs > 8_000L) advanceTo(TownStage.VENDOR_WALK, nowMs)
                    return false
                }
                if (state.storage != null) {
                    advanceTo(TownStage.STORAGE_DEPOSIT, nowMs)
                } else if (nowMs - lastActionAtMs >= 1_800L) {
                    dispatcher.sendSelect(npc.gid)
                    dispatcher.sendStorageList(npc.gid)
                    dispatcher.sendStorageOpen(npc.gid)
                    lastActionAtMs = nowMs
                } else if (nowMs - stageEnteredAtMs > 10_000L) {
                    advanceTo(TownStage.VENDOR_WALK, nowMs)
                }
            }
            TownStage.STORAGE_DEPOSIT -> {
                val anchor = town.services.storage ?: return advanceTo(TownStage.VENDOR_WALK, nowMs)
                val npc = findNpc(state, anchor, me) ?: return advanceTo(TownStage.VENDOR_WALK, nowMs)
                val room = state.storage
                val item = findNextStorableItem(state, config)
                val freeSlot = room?.firstFreeSlot()
                if (item == null || freeSlot == null || nowMs - stageEnteredAtMs > 20_000L) {
                    advanceTo(TownStage.VENDOR_WALK, nowMs)
                    return false
                }
                if (nowMs - lastActionAtMs >= 500L) {
                    dispatcher.sendStorageDeposit(npc.gid, item.slot, freeSlot)
                    lastActionAtMs = nowMs
                    worldStore.appendLog("BOT", "Stored ${item.name}")
                }
            }
            TownStage.VENDOR_WALK -> {
                val anchor = town.services.vendor ?: return finishTrip(nowMs)
                if (!needsRestock(state, config)) {
                    return finishTrip(nowMs)
                }
                if (walkTowardAnchor(me, anchor, dispatcher, nowMs, toleranceMeters = 5.0)) {
                    advanceTo(TownStage.VENDOR_OPEN, nowMs)
                }
            }
            TownStage.VENDOR_OPEN -> {
                val anchor = town.services.vendor ?: return finishTrip(nowMs)
                val npc = findNpc(state, anchor, me)
                if (npc == null) {
                    if (nowMs - stageEnteredAtMs > 8_000L) return finishTrip(nowMs)
                    return false
                }
                if (state.openShop?.npcGid == npc.gid) {
                    advanceTo(TownStage.VENDOR_BUY, nowMs)
                } else if (nowMs - lastActionAtMs >= 1_500L) {
                    dispatcher.sendSelect(npc.gid)
                    dispatcher.sendNpcOpenShop(npc.gid)
                    lastActionAtMs = nowMs
                } else if (nowMs - stageEnteredAtMs > 10_000L) {
                    return finishTrip(nowMs)
                }
            }
            TownStage.VENDOR_BUY -> {
                val shop = state.openShop ?: return finishTrip(nowMs)
                if (buyRetryCount >= 6 || nowMs - stageEnteredAtMs > 18_000L) {
                    return finishTrip(nowMs)
                }
                if (nowMs - lastActionAtMs < 650L) return false

                val curHpCount = state.inventory.filter { ItemClassifier.isHpPotion(it) }.sumOf { it.quantity }
                val curMpCount = state.inventory.filter { ItemClassifier.isMpPotion(it) }.sumOf { it.quantity }
                val curScrollCount = state.inventory.filter { ItemClassifier.isReturnScroll(it) }.sumOf { it.quantity }

                if (curHpCount < config.targetHpPotions) {
                    val offer = shop.offers.lastOrNull { it.name.contains("HP", ignoreCase = true) && it.name.contains("Potion", ignoreCase = true) }
                    if (offer != null && state.local.gold >= offer.price) {
                        val qty = (config.targetHpPotions - curHpCount).coerceIn(1, offer.maxStack)
                        dispatcher.sendShopBuy(shop.npcGid, offer.tab, offer.slot, qty)
                        lastActionAtMs = nowMs
                        buyRetryCount++
                        return false
                    }
                }
                if (curMpCount < config.targetMpPotions) {
                    val offer = shop.offers.lastOrNull { it.name.contains("MP", ignoreCase = true) && it.name.contains("Potion", ignoreCase = true) }
                    if (offer != null && state.local.gold >= offer.price) {
                        val qty = (config.targetMpPotions - curMpCount).coerceIn(1, offer.maxStack)
                        dispatcher.sendShopBuy(shop.npcGid, offer.tab, offer.slot, qty)
                        lastActionAtMs = nowMs
                        buyRetryCount++
                        return false
                    }
                }
                if (curScrollCount < config.targetReturnScrolls) {
                    val offer = shop.offers.firstOrNull { it.name.contains("Return Scroll", ignoreCase = true) }
                    if (offer != null && state.local.gold >= offer.price) {
                        val qty = (config.targetReturnScrolls - curScrollCount).coerceIn(1, offer.maxStack)
                        dispatcher.sendShopBuy(shop.npcGid, offer.tab, offer.slot, qty)
                        lastActionAtMs = nowMs
                        buyRetryCount++
                        return false
                    }
                }
                return finishTrip(nowMs)
            }
            TownStage.DONE -> return true
        }
        return false
    }

    private fun handleReturning(
        state: WorldState,
        town: TownInfo,
        me: WorldPoint,
        dispatcher: CommandDispatcher,
        nowMs: Long,
    ) {
        val nearTown = catalog.nearestTown(me)
        if (nearTown != null && nearTown.second <= 120.0) {
            townKey = nearTown.first.key
            nav.clear()
            advanceTo(TownStage.SELL_REPAIR_WALK, nowMs)
            return
        }

        val scroll = state.inventory.firstOrNull { ItemClassifier.isReturnScroll(it) }
        if (scroll != null && nowMs - lastActionAtMs >= 2_500L && nowMs - stageEnteredAtMs < 20_000L) {
            if (dispatcher.sendItemUse(scroll.slot, scroll.typeFlags)) {
                lastActionAtMs = nowMs
                return
            }
        }

        // Fall back to walking/teleports if no return scroll or scroll unavailable
        if (nowMs - stageEnteredAtMs > 20_000L || scroll == null) {
            if (!nav.isActive()) {
                val arr = town.arrival
                val dest = WorldPoint(arr.regionId, arr.x, arr.y, arr.z)
                nav.startPlan(planner.planRoute(me, dest, state.local.gold))
            }
            nav.tick(state, dispatcher, nowMs)
        }
    }

    private fun walkTowardAnchor(
        me: WorldPoint,
        anchor: NpcAnchor,
        dispatcher: CommandDispatcher,
        nowMs: Long,
        toleranceMeters: Double,
    ): Boolean {
        val target = WorldPoint(anchor.regionId, anchor.x, anchor.y, anchor.z)
        val distM = WorldCoordinateMath.toMeters(WorldCoordinateMath.planarDistance(me, target))
        if (distM.isFinite() && distM <= toleranceMeters) return true
        if (nowMs - lastActionAtMs >= 650L) {
            dispatcher.sendMove(target.regionId, target.x, target.y, target.z)
            lastActionAtMs = nowMs
        }
        return false
    }

    private fun findNpc(state: WorldState, anchor: NpcAnchor, me: WorldPoint) =
        state.entities.values
            .filter { it.kind == EntityKind.NPC && (anchor.refObjId == 0 || it.refObjId == anchor.refObjId) }
            .minByOrNull { WorldCoordinateMath.planarDistance(me, it.point) }

    private fun findNextStorableItem(state: WorldState, config: BotConfig) =
        if (!config.storeSoxAndElixirs) null
        else state.inventory.firstOrNull { item ->
            item.slot >= state.equipmentCount &&
                (ItemClassifier.isSealOrRare(item) || ItemClassifier.isElixirOrStone(item))
        }

    private fun needsRestock(state: WorldState, config: BotConfig): Boolean {
        val hpCount = state.inventory.filter { ItemClassifier.isHpPotion(it) }.sumOf { it.quantity }
        val mpCount = state.inventory.filter { ItemClassifier.isMpPotion(it) }.sumOf { it.quantity }
        val scrollCount = state.inventory.filter { ItemClassifier.isReturnScroll(it) }.sumOf { it.quantity }
        return hpCount < config.minHpPotions || mpCount < config.minMpPotions || scrollCount < 1
    }

    private fun advanceTo(next: TownStage, nowMs: Long): Boolean {
        stage = next
        stageEnteredAtMs = nowMs
        lastActionAtMs = 0L
        return false
    }

    private fun finishTrip(nowMs: Long): Boolean {
        stage = TownStage.DONE
        stageEnteredAtMs = nowMs
        return true
    }
}
