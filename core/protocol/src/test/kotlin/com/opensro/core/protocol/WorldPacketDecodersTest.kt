package com.opensro.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WorldPacketDecodersTest {
    @Test
    fun `vitals update decodes HP MP satiety and abnormal levels accurately`() {
        val payload = BinaryWriter().apply {
            writeU32(1001L) // gid
            writeU16(0x0001) // sourceFlags
            writeU8(0x01 or 0x02 or 0x04 or 0x08) // hp + mp + abnormal + satiety
            writeU32(4500L) // hp
            writeU32(1800L) // mp
            writeU16(900) // satiety
            writeU32(0x00000040L) // abnormal bit 6 (inside 0x017FCFC0 mask)
            writeU8(3) // abnormal level byte for bit 6
        }.toByteArray()

        val vitals = WorldPacketDecoders.decodeVitals(payload)
        assertEquals(1001L, vitals.gid)
        assertEquals(4500L, vitals.hp)
        assertEquals(1800L, vitals.mp)
        assertEquals(900, vitals.satiety)
        assertEquals(0x40L, vitals.abnormal)
    }

    @Test
    fun `native movement 0xB738 decodes destination and float32 source coordinates`() {
        val payload = BinaryWriter().apply {
            writeU32(55L)
            writeU8(1) // destination mode
            writeU16(25000) // to region
            writeI16(950) // to x
            writeI16(12) // to y
            writeI16(1340) // to z
            writeU8(1) // sourced = true
            writeU16(25000)
            writeF32(900.5f)
            writeF32(10.0f)
            writeF32(1300.25f)
        }.toByteArray()

        val mv = WorldPacketDecoders.decodeNativeMovement(payload)
        assertEquals(55L, mv.gid)
        assertEquals("destination", mv.kind)
        assertEquals(25000, mv.to?.regionId)
        assertEquals(950f, mv.to?.x)
        assertEquals(900.5f, mv.from?.x)
    }

    @Test
    fun `object list assembler decodes monster gold drop and teleport gate`() {
        val registry = WorldReferenceRegistry()
        registry.installFrom(
            refObjs = listOf(
                RefObjDto(refObjId = 1954, kind = "monster", tidWord = 0x100, name = "Mangyang", level = 1, maxHp = 45),
                RefObjDto(refObjId = 2094, kind = "teleport", name = "Jangan Gate"),
            ),
            refItems = listOf(
                RefItemDto(refObjId = 1, typeFlags = 0x2EC, name = "Gold"),
            ),
            refSkills = emptyList(),
        )

        val monsterBytes = BinaryWriter().apply {
            writeU32(1954)
            writeU32(7001) // gid
            writeU16(25000)
            writeF32(100f); writeF32(0f); writeF32(200f)
            writeU16(0) // heading
            writeU8(0) // not moving
            writeU8(1) // movementMode
            writeU8(0); writeU16(0) // padding when stationary
            writeU8(1); writeU8(0); writeU8(0) // life, motion, status
            writeF32(15f); writeF32(35f); writeF32(1f)
            writeU8(0) // 0 spawn skills
            writeU8(0) // mask (no custom name)
            writeU8(0x11) // grade: rarity 1 (champion)
        }.toByteArray()

        val goldBytes = BinaryWriter().apply {
            writeU32(1) // gold refObjId
            writeU32(350L) // gold amount
            writeU32(7002) // gid
            writeU16(25000)
            writeF32(105f); writeF32(0f); writeF32(205f)
            writeU16(0)
            writeU8(0) // no owner
            writeU8(0) // tint
        }.toByteArray()

        val gateBytes = BinaryWriter().apply {
            writeU32(2094)
            writeU32(7003)
            writeU16(25000)
            writeF32(1254f); writeF32(-32f); writeF32(1374f)
            writeU16(0)
        }.toByteArray()

        val assembler = ObjectListAssembler(registry)
        val startPayload = BinaryWriter().apply {
            writeU8(1) // spawn mode
            writeU16(3)
        }.toByteArray()
        assembler.start(startPayload)
        assembler.chunk(monsterBytes)
        assembler.chunk(goldBytes)
        assembler.chunk(gateBytes)
        val (spawns, despawns, warnings) = assembler.finalizeList()

        assertTrue(warnings.isEmpty())
        assertTrue(despawns.isEmpty())
        assertEquals(3, spawns.size)
        assertEquals("monster", spawns[0].kind)
        assertEquals("Mangyang", spawns[0].name)
        assertEquals(1, spawns[0].rarity)
        assertEquals("ground-item", spawns[1].kind)
        assertEquals(350L, spawns[1].goldAmount)
        assertEquals("teleport", spawns[2].kind)
        assertEquals("Jangan Gate", spawns[2].name)
    }

    @Test
    fun `points update decodes gold balance and skill points`() {
        val goldBytes = BinaryWriter().apply {
            writeU8(1)
            val balance = 1_234_567L
            writeU32(balance and 0xFFFFFFFFL)
            writeU32(balance ushr 32)
            writeU8(1)
        }.toByteArray()

        val pts = WorldPacketDecoders.decodePointsUpdate(goldBytes)
        assertNotNull(pts)
        assertEquals(1_234_567L, pts.gold)
        assertTrue(pts.notify)
    }

    @Test
    fun `reference registry merges external references with non-null bootstrap delta rows`() {
        val registry = WorldReferenceRegistry()
        val external = WorldReferencesDto(
            refObjSnapshot = listOf(
                RefObjDto(refObjId = 1954, kind = "monster", name = "Mangyang", level = 1),
            ),
            refItemSnapshot = listOf(
                RefItemDto(refObjId = 1, typeFlags = 0x2EC, name = "Gold"),
            ),
            refSkillSnapshot = listOf(
                RefSkillDto(id = 10, name = "Basic Attack"),
            ),
        )
        registry.installFrom(
            refObjs = listOf(
                RefObjDto(refObjId = 9001, kind = "monster", name = "Event Mob", level = 15),
            ),
            refItems = listOf(
                RefItemDto(refObjId = 2, typeFlags = 0x6C, name = "Special Potion"),
            ),
            refSkills = listOf(
                RefSkillDto(id = 20, name = "Delta Skill"),
            ),
            externalRefs = external,
        )
        assertEquals("Mangyang", registry.objects[1954]?.name)
        assertEquals("Event Mob", registry.objects[9001]?.name)
        assertEquals("Gold", registry.items[1]?.name)
        assertEquals("Special Potion", registry.items[2]?.name)
        assertEquals("Basic Attack", registry.skills[10]?.name)
        assertEquals("Delta Skill", registry.skills[20]?.name)
    }

    @Test
    fun `inventory use select storage and shop catalog decoders parse cleanly`() {
        val useOk = BinaryWriter().apply {
            writeU8(1)
            writeU8(14) // bag slot 14
            writeU16(49) // remaining
            writeU16(ItemTypeMasks.HP_POTION)
        }.toByteArray()
        val useAns = WorldPacketDecoders.decodeItemUseResponse(useOk)
        assertNotNull(useAns)
        assertTrue(useAns.ok)
        assertEquals(14, useAns.slot)
        assertEquals(49, useAns.remainingQuantity)

        val selectOk = BinaryWriter().apply {
            writeU8(1)
            writeU32(2001L)
            writeU8(1)
            writeU32(850L)
            writeU32(0L)
        }.toByteArray()
        val sel = WorldPacketDecoders.decodeTargetSelectResult(selectOk)
        assertNotNull(sel)
        assertTrue(sel.ok)
        assertEquals(2001L, sel.gid)
        assertEquals(850L, sel.hp)

        val registry = WorldReferenceRegistry()
        registry.installFrom(
            refObjs = emptyList(),
            refItems = listOf(RefItemDto(refObjId = 500, typeFlags = ItemTypeMasks.ELIXIR, name = "Elixir")),
            refSkills = emptyList(),
        )
        val storagePayload = BinaryWriter().apply {
            writeU8(150) // capacity
            writeU8(1) // 1 occupied slot
            writeU8(0) // slot 0
            writeU32(500L) // elixir refObjId
            writeU16(3) // quantity
        }.toByteArray()
        val storage = WorldPacketDecoders.decodeStorageList(storagePayload, registry)
        assertNotNull(storage)
        assertEquals(150, storage.capacity)
        assertEquals(setOf(0), storage.occupiedSlots)

        val shopJson = """{"version":1,"npc":3001,"name":"Potion Merchant","offers":[{"tab":0,"slot":1,"refObjId":100,"name":"HP Recovery Potion","price":"50","maxStack":50}]}"""
        val shop = WorldPacketDecoders.decodeShopCatalogControl(shopJson.toByteArray())
        assertNotNull(shop)
        assertEquals(3001L, shop.npcGid)
        assertEquals(1, shop.offers.size)
        assertEquals("HP Recovery Potion", shop.offers[0].name)
    }

    @Test
    fun `enter world wrapper handles Go null slices and nested ui skill rows`() {
        val wrapperJson = """
            {
              "v": 2,
              "references": {
                "path": "/transport/references/0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.json",
                "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "bytes": 128
              },
              "bootstrap": {
                "protocolVersion": 28,
                "nativeResult": 1,
                "inventorySlotCount": 45,
                "equipmentSlotCount": 13,
                "equipItems": null,
                "avatarItems": null,
                "refSkillSnapshot": null,
                "refItemSnapshot": null,
                "refObjSnapshot": null,
                "localPlayerEntry": {
                  "modelRef": 1907,
                  "walkSpeed": 18.5,
                  "runSpeed": 55.0,
                  "startProfile": { "regionId": 25000, "x": 969.0, "y": 0.0, "z": 1369.0, "angle": 0 }
                },
                "character": {
                  "name": "HeroNullTest",
                  "level": null,
                  "maxLevel": null,
                  "currentHp": 1200,
                  "maxHp": 1400,
                  "currentMp": 800,
                  "maxMp": 900,
                  "gold": 5000,
                  "experience": "42",
                  "skillPoints": 1500,
                  "statPoints": 0,
                  "berserkPoints": 4,
                  "skills": null
                }
              }
            }
        """.trimIndent()
        val wrapper = WorldPacketDecoders.parseEnterWorldWrapper(wrapperJson)
        val refsJson = """
            {
              "referencesVersion": 1,
              "skillLifecycleVersion": 1,
              "refSkillSnapshot": [
                {
                  "id": 310,
                  "group": 12,
                  "level": 3,
                  "ui": {
                    "name": "SKILL_CH_SWORD_01",
                    "cooldownMs": 3000,
                    "targetRequired": true
                  }
                }
              ],
              "refItemSnapshot": null,
              "refObjSnapshot": null
            }
        """.trimIndent()
        val refs = WorldPacketDecoders.parseWorldReferences(refsJson)
        val registry = WorldReferenceRegistry()
        val bootDto = wrapper.bootstrap!!
        registry.installFrom(bootDto.refObjSnapshot, bootDto.refItemSnapshot, bootDto.refSkillSnapshot, refs)
        val decoded = WorldPacketDecoders.buildBootstrap(bootDto, registry)

        assertEquals("HeroNullTest", decoded.characterName)
        assertEquals(1, decoded.level)
        assertEquals(1200L, decoded.hp)
        assertEquals(800L, decoded.mp)
        assertEquals(4, decoded.berserkGauge)
        assertEquals(0, decoded.learnedSkillIds.size)
        val sk = registry.skills[310]!!
        assertEquals("SKILL_CH_SWORD_01", sk.effectiveName)
        assertEquals(3000, sk.effectiveCooldownMs)
        assertTrue(sk.effectiveTargetRequired)
    }
}
