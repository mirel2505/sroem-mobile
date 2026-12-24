package com.opensro.core.protocol

object WorldCommandEncoder {
    private const val ACTION_EXECUTE = 1
    private const val ACTION_ATTACK = 1
    private const val ACTION_PICKUP = 2
    private const val ACTION_SKILL = 4
    private const val CHAT_RECEIPT_KEY = 255
    private const val MAX_CHAT_CHARS = 100

    fun encodePredictedMove(
        requestId: Int,
        regionId: Int,
        x: Int,
        y: Int,
        z: Int,
        cosGid: Long? = null,
    ): WireFrame {
        val w = BinaryWriter(if (cosGid == null) 14 else 19)
        if (cosGid == null) {
            w.writeU8(1)
            w.writeU32(requestId.toLong() and 0xFFFFFFFFL)
        } else {
            w.writeU8(2)
            w.writeU32(requestId.toLong() and 0xFFFFFFFFL)
            w.writeU32(cosGid)
            w.writeU8(1) // COS movement tag 1
        }
        w.writeU8(1) // waypoint destination mode
        w.writeU16(regionId)
        w.writeI16(x)
        w.writeI16(y)
        w.writeI16(z)
        return WireFrame(Opcodes.OP_PREDICTED_MOVE, w.toByteArray())
    }

    fun encodeSelectTarget(gid: Long): WireFrame {
        val w = BinaryWriter(4)
        w.writeU32(gid)
        return WireFrame(Opcodes.TARGET_SELECT, w.toByteArray())
    }

    fun encodeReleaseTarget(gid: Long): WireFrame {
        val w = BinaryWriter(4)
        w.writeU32(gid)
        return WireFrame(Opcodes.TARGET_RELEASE, w.toByteArray())
    }

    fun encodeNormalAttack(gid: Long): WireFrame {
        val w = BinaryWriter(7)
        w.writeU8(ACTION_EXECUTE)
        w.writeU8(ACTION_ATTACK)
        w.writeU8(1)
        w.writeU32(gid)
        return WireFrame(Opcodes.TARGET_INTERACT, w.toByteArray())
    }

    fun encodeCastSkill(skillId: Int, targetGid: Long? = null): WireFrame {
        val w = BinaryWriter(if (targetGid != null) 11 else 7)
        w.writeU8(ACTION_EXECUTE)
        w.writeU8(ACTION_SKILL)
        w.writeU32(skillId.toLong() and 0xFFFFFFFFL)
        if (targetGid != null) {
            w.writeU8(1)
            w.writeU32(targetGid)
        } else {
            w.writeU8(0)
        }
        return WireFrame(Opcodes.TARGET_INTERACT, w.toByteArray())
    }

    fun encodePickup(itemGid: Long): WireFrame {
        val w = BinaryWriter(7)
        w.writeU8(ACTION_EXECUTE)
        w.writeU8(ACTION_PICKUP)
        w.writeU8(1)
        w.writeU32(itemGid)
        return WireFrame(Opcodes.TARGET_INTERACT, w.toByteArray())
    }

    fun encodeCosPickup(cosGid: Long, itemGid: Long): WireFrame {
        val w = BinaryWriter(9)
        w.writeU32(cosGid)
        w.writeU8(8)
        w.writeU32(itemGid)
        return WireFrame(Opcodes.COS_COMMAND_REQUEST, w.toByteArray())
    }

    fun encodeItemUse(slot: Int, typeFlags: Int): WireFrame {
        val w = BinaryWriter(3)
        w.writeU8(slot)
        w.writeU16(typeFlags)
        return WireFrame(Opcodes.ITEM_USE_REQUEST, w.toByteArray())
    }

    fun encodeInventoryMove(srcSlot: Int, dstSlot: Int, quantity: Int): WireFrame {
        val w = BinaryWriter(5)
        w.writeU8(0)
        w.writeU8(srcSlot)
        w.writeU8(dstSlot)
        w.writeU16(quantity.coerceIn(1, 65535))
        return WireFrame(Opcodes.ITEM_MOVE_REQUEST, w.toByteArray())
    }

    fun encodeNpcOpenShop(npcGid: Long): WireFrame {
        val w = BinaryWriter(8)
        w.writeU32(npcGid)
        w.writeU32(1L) // NPC_SHOP_CAPABILITY
        return WireFrame(Opcodes.NPC_ACTION_REQUEST, w.toByteArray())
    }

    fun encodeShopBuy(npcGid: Long, tab: Int, shopSlot: Int, quantity: Int): WireFrame {
        val w = BinaryWriter(9)
        w.writeU8(8)
        w.writeU8(tab)
        w.writeU8(shopSlot)
        w.writeU16(quantity.coerceIn(1, 65535))
        w.writeU32(npcGid)
        return WireFrame(Opcodes.ITEM_MOVE_REQUEST, w.toByteArray())
    }

    fun encodeShopSell(npcGid: Long, bagSlot: Int, quantity: Int): WireFrame {
        val w = BinaryWriter(8)
        w.writeU8(9)
        w.writeU8(bagSlot)
        w.writeU16(quantity.coerceIn(1, 65535))
        w.writeU32(npcGid)
        return WireFrame(Opcodes.ITEM_MOVE_REQUEST, w.toByteArray())
    }

    fun encodeRepairAll(npcGid: Long): WireFrame {
        val w = BinaryWriter(5)
        w.writeU32(npcGid)
        w.writeU8(2) // REPAIR_ALL_SLOTS
        return WireFrame(Opcodes.REPAIR_REQUEST, w.toByteArray())
    }

    fun encodeStorageListRequest(npcGid: Long): WireFrame {
        val w = BinaryWriter(5)
        w.writeU32(npcGid)
        w.writeU8(0)
        return WireFrame(Opcodes.STORAGE_LIST_REQUEST, w.toByteArray())
    }

    fun encodeStorageOpen(npcGid: Long): WireFrame {
        val w = BinaryWriter(8)
        w.writeU32(npcGid)
        w.writeU32(4L) // STORAGE_FUNCTION
        return WireFrame(Opcodes.NPC_ACTION_REQUEST, w.toByteArray())
    }

    fun encodeStorageDeposit(npcGid: Long, bagSlot: Int, storageSlot: Int): WireFrame {
        val w = BinaryWriter(7)
        w.writeU8(2) // STORAGE_MOVE_DEPOSIT
        w.writeU8(bagSlot)
        w.writeU8(storageSlot)
        w.writeU32(npcGid)
        return WireFrame(Opcodes.ITEM_MOVE_REQUEST, w.toByteArray())
    }

    fun encodePortalUse(gateGid: Long, targetNodeId: Long): WireFrame {
        val w = BinaryWriter(9)
        w.writeU32(gateGid)
        w.writeU8(2)
        w.writeU32(targetNodeId)
        return WireFrame(Opcodes.PORTAL_REQUEST, w.toByteArray())
    }

    fun encodePortalReturn(gateGid: Long): WireFrame {
        val w = BinaryWriter(5)
        w.writeU32(gateGid)
        w.writeU8(1)
        return WireFrame(Opcodes.PORTAL_REQUEST, w.toByteArray())
    }

    fun encodeBerserk(): WireFrame = WireFrame(Opcodes.BERSERK_REQUEST, byteArrayOf(1))

    fun encodeRebirth(choice: Int = 1): WireFrame =
        WireFrame(Opcodes.LOCAL_REBIRTH_REQUEST, byteArrayOf(choice.toByte()))

    fun encodeChat(channel: Int, text: String, target: String = ""): WireFrame {
        val clean = text.replace("\u0000", "").take(MAX_CHAT_CHARS)
        val w = BinaryWriter(8 + clean.length * 2 + target.length)
        w.writeU8(channel)
        w.writeU8(CHAT_RECEIPT_KEY)
        if (channel == 2) {
            w.writeUtf8String(target)
        }
        w.writeU16(clean.length)
        for (ch in clean) {
            w.writeU16(ch.code)
        }
        return WireFrame(Opcodes.CHAT_REQUEST, w.toByteArray())
    }
}
