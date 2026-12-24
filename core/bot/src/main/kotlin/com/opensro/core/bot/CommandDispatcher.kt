package com.opensro.core.bot

interface CommandDispatcher {
    fun sendMove(regionId: Int, x: Float, y: Float, z: Float, cosGid: Long? = null): Boolean
    fun sendSelect(gid: Long): Boolean
    fun sendRelease(gid: Long): Boolean
    fun sendAttack(gid: Long): Boolean
    fun sendSkill(skillId: Int, targetGid: Long? = null): Boolean
    fun sendPickup(itemGid: Long): Boolean
    fun sendCosPickup(cosGid: Long, itemGid: Long): Boolean
    fun sendItemUse(slot: Int, typeFlags: Int): Boolean
    fun sendBerserk(): Boolean
    fun sendRebirth(choice: Int = 1): Boolean
    fun sendNpcOpenShop(npcGid: Long): Boolean
    fun sendShopBuy(npcGid: Long, tab: Int, shopSlot: Int, quantity: Int): Boolean
    fun sendShopSell(npcGid: Long, bagSlot: Int, quantity: Int): Boolean
    fun sendRepairAll(npcGid: Long): Boolean
    fun sendStorageList(npcGid: Long): Boolean
    fun sendStorageOpen(npcGid: Long): Boolean
    fun sendStorageDeposit(npcGid: Long, bagSlot: Int, storageSlot: Int): Boolean
    fun sendPortalUse(gateGid: Long, targetNodeId: Long): Boolean
    fun sendChat(channel: Int, text: String, target: String = ""): Boolean
}
