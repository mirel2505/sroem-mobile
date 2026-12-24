package com.opensro.core.bot

import com.opensro.core.protocol.ItemTypeMasks
import com.opensro.core.world.InventoryEntry

object ItemClassifier {
    fun isHpPotion(item: InventoryEntry): Boolean =
        ItemTypeMasks.masked(item.typeFlags) == ItemTypeMasks.HP_POTION

    fun isMpPotion(item: InventoryEntry): Boolean =
        ItemTypeMasks.masked(item.typeFlags) == ItemTypeMasks.MP_POTION

    fun isVigorPotion(item: InventoryEntry): Boolean =
        ItemTypeMasks.masked(item.typeFlags) == ItemTypeMasks.VIGOR_POTION

    fun isPill(item: InventoryEntry): Boolean {
        val m = ItemTypeMasks.masked(item.typeFlags)
        return m == ItemTypeMasks.PURIFICATION_PILL || m == ItemTypeMasks.UNIVERSAL_PILL
    }

    fun isPetHpPotion(item: InventoryEntry): Boolean {
        val m = ItemTypeMasks.masked(item.typeFlags)
        return m == ItemTypeMasks.PET_HP_POTION || m == ItemTypeMasks.PET_VIGOR
    }

    fun isReturnScroll(item: InventoryEntry): Boolean =
        ItemTypeMasks.isReturnScroll(item.typeFlags)

    fun isElixirOrStone(item: InventoryEntry): Boolean =
        ItemTypeMasks.isAlchemyItem(item.typeFlags)

    fun isSealOrRare(item: InventoryEntry): Boolean {
        val n = item.name.lowercase()
        val c = item.codename.lowercase()
        return n.contains("seal of") ||
            n.contains("sox") ||
            c.contains("_rare") ||
            c.contains("seal") ||
            item.plus >= 3
    }

    fun isSellableOrdinaryGear(item: InventoryEntry, equipmentCount: Int): Boolean {
        if (item.slot < equipmentCount) return false
        if (!ItemTypeMasks.isEquipment(item.typeFlags)) return false
        if (item.summonState != null || item.summonName != null) return false
        if (item.plus > 0) return false
        if (isSealOrRare(item)) return false
        return true
    }

    fun matchesLootRules(typeFlags: Int, goldAmount: Long, config: BotConfig): Boolean {
        if (!config.autoLoot) return false
        if (goldAmount > 0L || ItemTypeMasks.isGoldHeap(typeFlags)) return config.lootGold
        if (ItemTypeMasks.isEquipment(typeFlags)) return config.lootEquipment
        if (ItemTypeMasks.isAlchemyItem(typeFlags)) return config.lootAlchemy
        if (ItemTypeMasks.isPotionClass(typeFlags)) return config.lootPotions
        return config.lootOther
    }
}
