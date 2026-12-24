package com.opensro.core.bot

import com.opensro.core.nav.NavBytesLoader
import com.opensro.core.nav.NavRepository
import com.opensro.core.nav.TravelPlanner
import com.opensro.core.nav.WorldDataCatalog
import com.opensro.core.protocol.DecodedBootstrap
import com.opensro.core.protocol.DecodedEntity
import com.opensro.core.protocol.DecodedInventoryItem
import com.opensro.core.protocol.DecodedVitals
import com.opensro.core.protocol.ItemTypeMasks
import com.opensro.core.protocol.ProtocolEvent
import com.opensro.core.protocol.TransportPhase
import com.opensro.core.protocol.WorldPoint
import com.opensro.core.world.InventoryEntry
import com.opensro.core.world.WorldStateStore
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class RecordingDispatcher : CommandDispatcher {
    val moves = mutableListOf<WorldPoint>()
    val selects = mutableListOf<Long>()
    val releases = mutableListOf<Long>()
    val attacks = mutableListOf<Long>()
    val skills = mutableListOf<Pair<Int, Long?>>()
    val pickups = mutableListOf<Long>()
    val cosPickups = mutableListOf<Pair<Long, Long>>()
    val itemUses = mutableListOf<Pair<Int, Int>>()
    var berserks = 0
    val rebirths = mutableListOf<Int>()
    val shopSells = mutableListOf<Triple<Long, Int, Int>>()

    override fun sendMove(regionId: Int, x: Float, y: Float, z: Float, cosGid: Long?): Boolean {
        moves += WorldPoint(regionId, x, y, z)
        return true
    }

    override fun sendSelect(gid: Long): Boolean {
        selects += gid
        return true
    }

    override fun sendRelease(gid: Long): Boolean {
        releases += gid
        return true
    }

    override fun sendAttack(gid: Long): Boolean {
        attacks += gid
        return true
    }

    override fun sendSkill(skillId: Int, targetGid: Long?): Boolean {
        skills += skillId to targetGid
        return true
    }

    override fun sendPickup(itemGid: Long): Boolean {
        pickups += itemGid
        return true
    }

    override fun sendCosPickup(cosGid: Long, itemGid: Long): Boolean {
        cosPickups += cosGid to itemGid
        return true
    }

    override fun sendItemUse(slot: Int, typeFlags: Int): Boolean {
        itemUses += slot to typeFlags
        return true
    }

    override fun sendBerserk(): Boolean {
        berserks++
        return true
    }

    override fun sendRebirth(choice: Int): Boolean {
        rebirths += choice
        return true
    }

    override fun sendNpcOpenShop(npcGid: Long): Boolean = true

    override fun sendShopBuy(npcGid: Long, tab: Int, shopSlot: Int, quantity: Int): Boolean = true

    override fun sendShopSell(npcGid: Long, bagSlot: Int, quantity: Int): Boolean {
        shopSells += Triple(npcGid, bagSlot, quantity)
        return true
    }

    override fun sendRepairAll(npcGid: Long): Boolean = true
    override fun sendStorageList(npcGid: Long): Boolean = true
    override fun sendStorageOpen(npcGid: Long): Boolean = true
    override fun sendStorageDeposit(npcGid: Long, bagSlot: Int, storageSlot: Int): Boolean = true
    override fun sendPortalUse(gateGid: Long, targetNodeId: Long): Boolean = true
    override fun sendChat(channel: Int, text: String, target: String): Boolean = true
}

class BotEngineTest {
    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("app/src/main/assets/$relativePath"),
            File("../app/src/main/assets/$relativePath"),
            File("../../app/src/main/assets/$relativePath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate asset $relativePath from ${File(".").absolutePath}")
    }

    private fun buildWorldEnv(): Pair<WorldDataCatalog, TravelPlanner> {
        val catalog = WorldDataCatalog(
            navIndexJson = resolveAssetFile("worlddata/nav_index.json").readText(),
            townsJson = resolveAssetFile("worlddata/towns.json").readText(),
            travelJson = resolveAssetFile("worlddata/travel.json").readText(),
            spotsJson = resolveAssetFile("worlddata/spots.json").readText(),
        )
        val navRepo = NavRepository(
            catalog = catalog,
            loader = NavBytesLoader { fileName ->
                runCatching { resolveAssetFile("worlddata/nav/$fileName").readBytes() }.getOrNull()
            },
        )
        return catalog to TravelPlanner(catalog, navRepo)
    }

    private fun bootstrapInWorld(
        store: WorldStateStore,
        startPoint: WorldPoint,
        hp: Long = 2000L,
        mp: Long = 1500L,
        gold: Long = 50_000L,
        items: List<DecodedInventoryItem> = emptyList(),
        nowMs: Long = 1_000L,
    ) {
        val bootstrap = DecodedBootstrap(
            characterName = "FarmKing",
            localModelRef = 1907,
            startPoint = startPoint,
            walkSpeed = 20f,
            runSpeed = 60f,
            level = 42,
            maxLevel = 110,
            hp = hp,
            mp = mp,
            maxHp = 2000L,
            maxMp = 1500L,
            gold = gold,
            experience = "100",
            skillPoints = 4000L,
            statPoints = 3,
            berserkGauge = 1,
            inventorySlotCount = 45,
            equipmentSlotCount = 13,
            learnedSkillIds = emptyList(),
            skillsCatalog = emptyMap(),
            itemsCatalog = emptyMap(),
            objectsCatalog = emptyMap(),
            items = items,
        )
        store.applyEvent(ProtocolEvent.PhaseChanged(TransportPhase.IN_WORLD, "In World"), nowMs)
        store.applyEvent(ProtocolEvent.BootstrapLoaded(bootstrap), nowMs)
        store.applyEvent(ProtocolEvent.LocalLatched(gid = 100L, serverClock = 1L), nowMs)
    }

    @Test
    fun `item classifier never sells worn plus rare potions scrolls or elixirs`() {
        val equipFlags = 0x002C // ordinary weapon/armor equipment bits
        val wornSword = InventoryEntry(0, 100, equipFlags, "Sword", "ITEM_CH_SWORD_01_A", 1, 0, 50)
        val bagOrdinary = InventoryEntry(13, 101, equipFlags, "Blade", "ITEM_CH_BLADE_01_A", 1, 0, 50)
        val bagPlusOne = InventoryEntry(14, 102, equipFlags, "Blade (+1)", "ITEM_CH_BLADE_01_A", 1, 1, 50)
        val bagSeal = InventoryEntry(15, 103, equipFlags, "Seal of Star Sword", "ITEM_CH_SWORD_01_A_RARE", 1, 0, 50)
        val bagPotion = InventoryEntry(16, 104, ItemTypeMasks.HP_POTION, "HP Potion", "ITEM_ETC_HP_POTION", 50, 0, 0)
        val bagScroll = InventoryEntry(17, 105, 0x09EC, "Return Scroll", "ITEM_ETC_SCROLL_RETURN_01", 5, 0, 0)
        val bagElixir = InventoryEntry(18, 106, ItemTypeMasks.ELIXIR, "Elixir (Weapon)", "ITEM_ETC_ARCHEMY_REINFORCE_RECIPE_WEAPON_B", 3, 0, 0)

        assertFalse(ItemClassifier.isSellableOrdinaryGear(wornSword, 13))
        assertTrue(ItemClassifier.isSellableOrdinaryGear(bagOrdinary, 13))
        assertFalse(ItemClassifier.isSellableOrdinaryGear(bagPlusOne, 13))
        assertFalse(ItemClassifier.isSellableOrdinaryGear(bagSeal, 13))
        assertFalse(ItemClassifier.isSellableOrdinaryGear(bagPotion, 13))
        assertFalse(ItemClassifier.isSellableOrdinaryGear(bagScroll, 13))
        assertFalse(ItemClassifier.isSellableOrdinaryGear(bagElixir, 13))
    }

    @Test
    fun `monster filter exclude wins over include and toggling updates bot state`() {
        val (catalog, planner) = buildWorldEnv()
        val store = WorldStateStore()
        val dispatcher = RecordingDispatcher()
        val engine = BotEngine(store, catalog, planner, dispatcher)

        val filter = MonsterFilter(
            includeNames = setOf("Tiger", "Chakji"),
            excludeNames = setOf("Tiger"),
            minLevel = 15,
            maxLevel = 25,
        )
        assertFalse(filter.matches("Tiger", 20))
        assertTrue(filter.matches("chakji", 20))
        assertFalse(filter.matches("Chakji", 30))

        engine.toggleIncludeMonster("Mangyang")
        assertTrue(engine.state.value.config.monsterFilter.includeNames.contains("Mangyang"))

        engine.toggleExcludeMonster("Mangyang")
        assertFalse(engine.state.value.config.monsterFilter.includeNames.contains("Mangyang"))
        assertTrue(engine.state.value.config.monsterFilter.excludeNames.contains("Mangyang"))

        engine.clearMonsterFilter()
        assertTrue(engine.state.value.config.monsterFilter.isEmpty)

        val spot = catalog.findSpots(targetLevel = 20, townKey = "CH", limit = 1).first()
        engine.selectSpot(spot)
        assertEquals(spot, engine.state.value.selectedSpot)
        assertTrue(store.state.value.logs.any { it.message.contains("Lv.${spot.spot.level}") })
    }

    @Test
    fun `survival controller uses hp mp potions and auto-revives when active`() {
        val (catalog, planner) = buildWorldEnv()
        val store = WorldStateStore()
        val dispatcher = RecordingDispatcher()
        val engine = BotEngine(store, catalog, planner, dispatcher)
        val outdoor = WorldPoint(regionId = 25001, x = 969f, y = 0f, z = 1369f)
        val items = listOf(
            DecodedInventoryItem(13, 1, ItemTypeMasks.HP_POTION, "HP Potion", "ITEM_ETC_HP_POTION", 20, 0, 0),
            DecodedInventoryItem(14, 2, ItemTypeMasks.MP_POTION, "MP Potion", "ITEM_ETC_MP_POTION", 20, 0, 0),
        )
        bootstrapInWorld(store, outdoor, hp = 800L, mp = 300L, items = items, nowMs = 1_000L)

        // HP is 40% <= 65% threshold -> uses HP potion first
        engine.tickOnce(nowMs = 1_500L)
        assertTrue(dispatcher.itemUses.any { it.first == 13 && it.second == ItemTypeMasks.HP_POTION })

        // Raise HP above threshold and tick past potion interval -> uses MP potion (20% <= 45%)
        store.applyEvent(ProtocolEvent.VitalsChanged(DecodedVitals(100L, 0, hp = 1900L)), nowMs = 2_000L)
        engine.tickOnce(nowMs = 2_100L)
        assertTrue(dispatcher.itemUses.any { it.first == 14 && it.second == ItemTypeMasks.MP_POTION })

        // Start hunting at outdoor spot then die -> should send rebirth after >= 2000ms
        assertTrue(engine.startHunting(nowMs = 2_200L))
        store.applyEvent(ProtocolEvent.StateRefreshed(100L, channel = 0, value = 2), nowMs = 3_000L)
        engine.tickOnce(nowMs = 3_100L)
        assertTrue(dispatcher.rebirths.isEmpty())
        engine.tickOnce(nowMs = 5_300L)
        assertEquals(listOf(1), dispatcher.rebirths)
    }

    @Test
    fun `startHunting rejects starting inside Jangan without saved outdoor spot`() {
        val (catalog, planner) = buildWorldEnv()
        val store = WorldStateStore()
        val dispatcher = RecordingDispatcher()
        val engine = BotEngine(store, catalog, planner, dispatcher)
        val jangan = WorldPoint(regionId = 25000, x = 969f, y = 0f, z = 1369f)
        bootstrapInWorld(store, jangan, nowMs = 1_000L)

        assertFalse(engine.startHunting(nowMs = 1_200L))
        assertEquals(BotMode.IDLE, engine.state.value.mode)
        assertTrue(store.state.value.logs.any { it.level == "WARN" && it.message.contains("Jangan") })
    }

    @Test
    fun `combat targets matching monster and pickup pet loots gold drop concurrently`() {
        val (catalog, planner) = buildWorldEnv()
        val store = WorldStateStore()
        val dispatcher = RecordingDispatcher()
        val engine = BotEngine(store, catalog, planner, dispatcher)
        val outdoor = WorldPoint(regionId = 25001, x = 1000f, y = 0f, z = 1000f)
        bootstrapInWorld(store, outdoor, nowMs = 1_000L)

        val skippedMob = DecodedEntity(2001L, 1981, "monster", "Chakji", 20, 800L, WorldPoint(25001, 1020f, 0f, 1000f))
        val targetMob = DecodedEntity(2002L, 1980, "monster", "Tiger", 20, 800L, WorldPoint(25001, 1060f, 0f, 1000f))
        val goldDrop = DecodedEntity(3001L, 1, "ground-item", "Gold", 0, 0L, WorldPoint(25001, 1040f, 0f, 1000f), goldAmount = 450L)
        store.applyEvent(ProtocolEvent.EntitiesBatch(listOf(skippedMob, targetMob, goldDrop), emptyList()), nowMs = 1_100L)
        store.applyEvent(
            ProtocolEvent.CosRecordCreated(5001L, 900, band = 4, name = "Rabbit", hp = 100, mp = 0, satiety = 100, dead = false, inventorySlot = 15),
            nowMs = 1_100L,
        )

        engine.toggleIncludeMonster("Tiger")
        assertTrue(engine.startHunting(nowMs = 1_200L))

        // Tick 1: selects Tiger (skips closer Chakji) and sends pickup pet command for goldDrop
        engine.tickOnce(nowMs = 2_000L)
        assertEquals(listOf(2002L), dispatcher.selects)
        assertEquals(listOf(5001L to 3001L), dispatcher.cosPickups)

        // Tick 2 (>= 420ms later): attacks Tiger via normal attack fallback
        engine.tickOnce(nowMs = 2_600L)
        assertEquals(listOf(2002L), dispatcher.attacks)
    }

    @Test
    fun `startGoldFarm walks from Jangan to lower-level spot and transitions to hunting on arrival`() {
        val (catalog, planner) = buildWorldEnv()
        val store = WorldStateStore()
        val dispatcher = RecordingDispatcher()
        val engine = BotEngine(store, catalog, planner, dispatcher)
        val jangan = WorldPoint(regionId = 25000, x = 969f, y = 0f, z = 1369f)
        bootstrapInWorld(store, jangan, nowMs = 1_000L)

        val spotMatch = catalog.findSpots(targetLevel = 15, townKey = "CH", playerPoint = jangan, limit = 1).first()
        val spotDest = WorldPoint(spotMatch.spot.regionId, spotMatch.spot.x, spotMatch.spot.y, spotMatch.spot.z)

        engine.startGoldFarm(spotMatch = spotMatch, mobName = null, sellGear = true, limitLevelBand = true, nowMs = 1_200L)
        assertEquals(BotMode.WALKING_TO_SPOT, engine.state.value.mode)
        assertTrue(engine.state.value.activeRoutePreview.isNotEmpty())

        // Walking tick emits move packets toward waypoints
        engine.tickOnce(nowMs = 2_000L)
        assertTrue(dispatcher.moves.isNotEmpty())

        // Simulate arriving at spot coordinates -> transitions to HUNTING on next tick
        store.applyEvent(ProtocolEvent.PositionCorrected(gid = 100L, point = spotDest, hardReset = true), nowMs = 3_000L)
        engine.tickOnce(nowMs = 3_100L)
        assertEquals(BotMode.HUNTING, engine.state.value.mode)
        assertTrue(engine.state.value.activeRoutePreview.isEmpty())
    }
}