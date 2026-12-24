package com.opensro.core.world

import com.opensro.core.protocol.DecodedBootstrap
import com.opensro.core.protocol.DecodedEntity
import com.opensro.core.protocol.DecodedInventoryItem
import com.opensro.core.protocol.DecodedMovement
import com.opensro.core.protocol.DecodedShopOffer
import com.opensro.core.protocol.DecodedVitals
import com.opensro.core.protocol.ItemTypeMasks
import com.opensro.core.protocol.ProtocolEvent
import com.opensro.core.protocol.WorldPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorldStateStoreTest {
    @Test
    fun `coordinate math computes exact cross-sector distances and meters`() {
        val a = WorldPoint(regionId = 25000, x = 1900f, y = 0f, z = 1000f)
        // Next sector right in X (25001 = 25000 + 1): local x=20 is 40 units away
        val b = WorldPoint(regionId = 25001, x = 20f, y = 0f, z = 1000f)
        val distUnits = WorldCoordinateMath.planarDistance(a, b)
        assertEquals(40.0, distUnits, 0.001)
        assertEquals(4.0, WorldCoordinateMath.toMeters(distUnits), 0.001)

        // Dungeon vs outdoor returns infinity
        val dungeon = WorldPoint(regionId = 0x8001, x = 100f, y = 0f, z = 100f)
        assertTrue(WorldCoordinateMath.planarDistance(a, dungeon).isInfinite())
    }

    @Test
    fun `store tracks bootstrap, nearby monsters, vitals, death kills, and gold gain`() {
        val store = WorldStateStore()
        val bootstrap = DecodedBootstrap(
            characterName = "FarmKing",
            localModelRef = 1907,
            startPoint = WorldPoint(25000, 969f, 0f, 1369f),
            walkSpeed = 20f,
            runSpeed = 60f,
            level = 42,
            maxLevel = 110,
            hp = 2000,
            mp = 1500,
            maxHp = 2200,
            maxMp = 1600,
            gold = 50_000L,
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
            items = emptyList(),
        )
        store.applyEvent(ProtocolEvent.BootstrapLoaded(bootstrap), nowMs = 1000L)
        store.applyEvent(ProtocolEvent.LocalLatched(gid = 100L, serverClock = 1L), nowMs = 1000L)

        val tiger = DecodedEntity(
            gid = 2001L,
            refObjId = 1980,
            kind = "monster",
            name = "Tiger",
            level = 20,
            maxHp = 1200L,
            point = WorldPoint(25000, 1069f, 0f, 1369f),
            rarity = 3, // Giant
        )
        store.applyEvent(ProtocolEvent.EntitiesBatch(listOf(tiger), emptyList()), nowMs = 1000L)

        // Move monster closer after 500ms
        store.applyEvent(
            ProtocolEvent.MovementUpdated(
                DecodedMovement(
                    gid = 2001L,
                    kind = "destination",
                    from = tiger.point,
                    to = WorldPoint(25000, 1019f, 0f, 1369f),
                    heading = null,
                ),
            ),
            nowMs = 1500L,
        )
        val interpolated = store.state.value.entities[2001L]!!.currentPoint(nowMs = 2000L)
        assertTrue(interpolated.x < 1069f && interpolated.x >= 1019f)

        val nearby = store.nearbyMonstersGrouped(nowMs = 2000L)
        assertEquals(1, nearby.size)
        assertEquals("Tiger", nearby[0].name)

        // HP update & death -> kill increment
        store.applyEvent(ProtocolEvent.VitalsChanged(DecodedVitals(2001L, 0, hp = 400L)), nowMs = 2100L)
        assertEquals(400L, store.state.value.entities[2001L]?.hp)
        store.applyEvent(ProtocolEvent.StateRefreshed(2001L, channel = 0, value = 2), nowMs = 2200L)
        assertFalse(store.state.value.entities[2001L]!!.alive)
        assertEquals(1, store.state.value.diagnostics.kills)

        // Gold gain tracking
        store.applyEvent(ProtocolEvent.PointsUpdated(gold = 55_400L, notify = true), nowMs = 2300L)
        assertEquals(5_400L, store.state.value.diagnostics.sessionGoldDelta)
    }

    @Test
    fun `store tracks inventory deltas shop delivery storage deposit and pickup pet`() {
        val store = WorldStateStore()
        val pot = DecodedInventoryItem(
            slot = 13,
            refObjId = 100,
            typeFlags = ItemTypeMasks.HP_POTION,
            name = "HP Potion",
            codename = "ITEM_ETC_HP_POTION",
            quantity = 10,
            plus = 0,
            durability = 0L,
        )
        store.applyEvent(ProtocolEvent.InventorySlotUpdated(13, pot), nowMs = 1000L)
        assertEquals(10, store.state.value.inventory.first { it.slot == 13 }.quantity)

        // Potion use decrements and sets category 1 cooldown
        store.applyEvent(ProtocolEvent.ItemUseAnswered(true, 13, 9, ItemTypeMasks.HP_POTION), nowMs = 1100L)
        assertEquals(9, store.state.value.inventory.first { it.slot == 13 }.quantity)
        assertTrue((store.state.value.potionCooldownsUntilMs[1] ?: 0L) > 1100L)

        // Shop catalog + delivery updates bag
        store.applyEvent(
            ProtocolEvent.ShopCatalogLoaded(3001L, "Vendor", listOf(DecodedShopOffer(0, 1, 100, "HP Potion", 50L, 50))),
            nowMs = 1200L,
        )
        assertEquals(3001L, store.state.value.openShop?.npcGid)
        store.applyEvent(ProtocolEvent.ShopItemsDelivered(listOf(pot.copy(quantity = 50))), nowMs = 1300L)
        assertEquals(50, store.state.value.inventory.first { it.slot == 13 }.quantity)

        // Storage load & deposit
        store.applyEvent(ProtocolEvent.StorageLoaded(150, setOf(0, 1)), nowMs = 1400L)
        assertEquals(2, store.state.value.storage?.firstFreeSlot())
        store.applyEvent(ProtocolEvent.StorageDeposited(13, 2), nowMs = 1500L)
        assertTrue(store.state.value.inventory.none { it.slot == 13 })
        assertEquals(3, store.state.value.storage?.firstFreeSlot())

        // Pickup pet registration
        store.applyEvent(
            ProtocolEvent.CosRecordCreated(5001L, 900, band = 4, name = "Rabbit", hp = 100, mp = 0, satiety = 100, dead = false, inventorySlot = 14),
            nowMs = 1600L,
        )
        assertTrue(store.state.value.cosPets[5001L]?.isPickupPet == true)
    }
}
