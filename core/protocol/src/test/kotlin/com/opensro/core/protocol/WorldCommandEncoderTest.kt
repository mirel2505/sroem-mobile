package com.opensro.core.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorldCommandEncoderTest {
    @Test
    fun `predicted move attack skill pickup and item encoders produce exact OpenSRO wire frames`() {
        val mv = WorldCommandEncoder.encodePredictedMove(7, 25000, 969, 0, 1369)
        assertEquals(Opcodes.OP_PREDICTED_MOVE, mv.opcode)
        assertEquals(14, mv.payload.size)
        val mvr = BinaryReader(mv.payload)
        assertEquals(1, mvr.readU8())
        assertEquals(7L, mvr.readU32())
        assertEquals(1, mvr.readU8())
        assertEquals(25000, mvr.readU16())
        assertEquals(969, mvr.readI16())
        assertEquals(0, mvr.readI16())
        assertEquals(1369, mvr.readI16())

        val atk = WorldCommandEncoder.encodeNormalAttack(2001L)
        assertEquals(Opcodes.TARGET_INTERACT, atk.opcode)
        assertEquals(7, atk.payload.size)
        assertEquals(1, atk.payload[0].toInt())
        assertEquals(1, atk.payload[1].toInt())
        assertEquals(2001L, BinaryReader(atk.payload, 3).readU32())

        val skill = WorldCommandEncoder.encodeCastSkill(1234, 2001L)
        assertEquals(Opcodes.TARGET_INTERACT, skill.opcode)
        assertEquals(11, skill.payload.size)
        val sr = BinaryReader(skill.payload)
        assertEquals(1, sr.readU8())
        assertEquals(4, sr.readU8())
        assertEquals(1234L, sr.readU32())
        assertEquals(1, sr.readU8())
        assertEquals(2001L, sr.readU32())

        val selfBuff = WorldCommandEncoder.encodeCastSkill(999, null)
        assertEquals(7, selfBuff.payload.size)
        assertEquals(0, selfBuff.payload[6].toInt())

        val pickup = WorldCommandEncoder.encodeCosPickup(500L, 600L)
        assertEquals(Opcodes.COS_COMMAND_REQUEST, pickup.opcode)
        assertEquals(9, pickup.payload.size)
        val pr = BinaryReader(pickup.payload)
        assertEquals(500L, pr.readU32())
        assertEquals(8, pr.readU8())
        assertEquals(600L, pr.readU32())
    }

    @Test
    fun `commerce storage portal repair and chat encoders match protocol layouts`() {
        val buy = WorldCommandEncoder.encodeShopBuy(npcGid = 4001L, tab = 0, shopSlot = 2, quantity = 50)
        assertEquals(Opcodes.ITEM_MOVE_REQUEST, buy.opcode)
        assertEquals(9, buy.payload.size)
        val br = BinaryReader(buy.payload)
        assertEquals(8, br.readU8())
        assertEquals(0, br.readU8())
        assertEquals(2, br.readU8())
        assertEquals(50, br.readU16())
        assertEquals(4001L, br.readU32())

        val sell = WorldCommandEncoder.encodeShopSell(npcGid = 4001L, bagSlot = 15, quantity = 1)
        assertEquals(8, sell.payload.size)
        assertEquals(9, sell.payload[0].toInt())
        assertEquals(15, sell.payload[1].toInt())

        val repair = WorldCommandEncoder.encodeRepairAll(4002L)
        assertEquals(Opcodes.REPAIR_REQUEST, repair.opcode)
        assertEquals(5, repair.payload.size)
        assertEquals(2, repair.payload[4].toInt())

        val deposit = WorldCommandEncoder.encodeStorageDeposit(4003L, bagSlot = 20, storageSlot = 3)
        assertEquals(7, deposit.payload.size)
        assertEquals(2, deposit.payload[0].toInt())

        val portal = WorldCommandEncoder.encodePortalUse(gateGid = 7003L, targetNodeId = 2L)
        assertEquals(Opcodes.PORTAL_REQUEST, portal.opcode)
        assertEquals(9, portal.payload.size)
        assertEquals(2, portal.payload[4].toInt())
        assertEquals(2L, BinaryReader(portal.payload, 5).readU32())

        val chat = WorldCommandEncoder.encodeChat(1, "Hi")
        assertEquals(Opcodes.CHAT_REQUEST, chat.opcode)
        assertEquals(8, chat.payload.size)
        assertEquals(1, chat.payload[0].toInt())
        assertEquals(255, chat.payload[1].toInt() and 0xFF)
    }

    @Test
    fun `item type mask classification helpers distinguish gear potions gold and return scrolls`() {
        assertTrue(ItemTypeMasks.isGoldHeap(0x2EC))
        assertTrue(ItemTypeMasks.isPotionClass(ItemTypeMasks.HP_POTION))
        assertTrue(ItemTypeMasks.isAlchemyItem(ItemTypeMasks.ELIXIR))
        // Return scroll: TID 3.3.3.1 => ((3<<11) or 0x180 or 0x60 or 0x0c) with subtype 1 => 0x09EC
        assertTrue(ItemTypeMasks.isReturnScroll(0x09EC))
        assertFalse(ItemTypeMasks.isEquipment(0x09EC))
    }
}
