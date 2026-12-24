package com.opensro.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val DUNGEON_REGION_BIT = 0x8000
private const val DYNAMIC_OBJECT_REF = 0xFFFFFFFFL.toInt()
private const val ABNORMAL_LEVEL_MASK = 0x017FCFC0L

class WorldReferenceRegistry {
    val objects = HashMap<Int, RefObjDto>(8192)
    val items = HashMap<Int, RefItemDto>(8192)
    val skills = HashMap<Int, RefSkillDto>(4096)

    fun clear() {
        objects.clear()
        items.clear()
        skills.clear()
    }

    fun installFrom(
        refObjs: List<RefObjDto>?,
        refItems: List<RefItemDto>?,
        refSkills: List<RefSkillDto>?,
        externalRefs: WorldReferencesDto? = null,
    ) {
        if (externalRefs != null) {
            clear()
            for (obj in externalRefs.refObjSnapshot.orEmpty()) objects[obj.refObjId] = obj
            for (item in externalRefs.refItemSnapshot.orEmpty()) items[item.refObjId] = item
            for (skill in externalRefs.refSkillSnapshot.orEmpty()) skills[skill.id] = skill
        } else if (refObjs != null) {
            clear()
        }
        // Merge own / delta rows from bootstrap
        refObjs?.forEach { objects[it.refObjId] = it }
        refItems?.forEach { items[it.refObjId] = it }
        refSkills?.forEach { skills[it.id] = it }
    }
}

object WorldPacketDecoders {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseEnterWorldWrapper(jsonText: String): EnterWorldWrapperDto =
        json.decodeFromString(jsonText)

    fun parseWorldReferences(jsonText: String): WorldReferencesDto =
        json.decodeFromString(jsonText)

    fun buildBootstrap(
        dto: EnterWorldBootstrapDto,
        registry: WorldReferenceRegistry,
    ): DecodedBootstrap {
        val localEntry = dto.localPlayerEntry
            ?: throw ProtocolDecodeException("Missing localPlayerEntry in EnterWorld bootstrap")
        val charDto = dto.character
            ?: throw ProtocolDecodeException("Missing character in EnterWorld bootstrap")
        val sp = localEntry.startProfile ?: StartProfileDto()

        val decodedItems = dto.equipItems.orEmpty().mapNotNull { row ->
            runCatching {
                decodeInventoryItemRow(row, registry)
            }.getOrNull()
        }

        return DecodedBootstrap(
            characterName = charDto.name,
            localModelRef = localEntry.modelRef,
            startPoint = WorldPoint(
                regionId = sp.regionId,
                x = sp.x,
                y = sp.y,
                z = sp.z,
                heading = sp.angle,
            ),
            walkSpeed = localEntry.walkSpeed.takeIf { it > 0f } ?: 20f,
            runSpeed = localEntry.runSpeed.takeIf { it > 0f } ?: 50f,
            level = charDto.level ?: 1,
            maxLevel = charDto.maxLevel ?: 110,
            hp = charDto.hp ?: charDto.currentHp ?: 0L,
            mp = charDto.mp ?: charDto.currentMp ?: 0L,
            maxHp = charDto.maxHp ?: 0L,
            maxMp = charDto.maxMp ?: 0L,
            gold = jsonLongOrZero(charDto.gold),
            experience = jsonStringOrZero(charDto.experience),
            skillPoints = charDto.skillPoints ?: 0L,
            statPoints = charDto.statPoints ?: 0,
            berserkGauge = charDto.berserkPoints ?: charDto.berserkGauge ?: 0,
            inventorySlotCount = dto.inventorySlotCount,
            equipmentSlotCount = dto.equipmentSlotCount,
            learnedSkillIds = charDto.skills.orEmpty(),
            skillsCatalog = registry.skills.toMap(),
            itemsCatalog = registry.items.toMap(),
            objectsCatalog = registry.objects.toMap(),
            items = decodedItems,
        )
    }

    fun decodeInventoryItemRow(
        row: BootstrapItemRowDto,
        registry: WorldReferenceRegistry,
    ): DecodedInventoryItem? {
        val body = row.body.orEmpty()
        if (body.isEmpty()) return null
        val bytes = ByteArray(body.size) { idx -> (body[idx] and 0xFF).toByte() }
        return decodeInventoryItemAt(bytes, 0, row.slot, registry).first
    }

    fun decodeInventoryItemAt(
        bytes: ByteArray,
        offset: Int,
        slot: Int,
        registry: WorldReferenceRegistry,
    ): Pair<DecodedInventoryItem?, Int> {
        val r = BinaryReader(bytes, offset)
        val refObjId = r.readU32().toInt()
        if (refObjId == 0) return null to r.offset
        val itemRef = registry.items[refObjId]
        val typeFlags = itemRef?.typeFlags ?: 0
        val name = itemRef?.name?.takeIf { it.isNotBlank() } ?: itemRef?.codename ?: "Item#$refObjId"
        val codename = itemRef?.codename ?: ""

        var quantity = 1
        var plus = 0
        var durability = 0L
        var summonState: Int? = null
        var summonName: String? = null

        fun skipMagicOptions() {
            val count = r.readU8().coerceAtMost(12)
            repeat(count) { r.readU64() }
        }

        val band = typeFlags and 0x60
        val group = typeFlags and 0x780
        val sub = typeFlags and 0xF800

        when (band) {
            0x20 -> {
                plus = r.readU8()
                r.readU64() // variance
                durability = r.readU32()
                skipMagicOptions()
                if (itemRef?.rent == true) {
                    r.readU64() // rent deadline ms
                }
            }
            0x60 -> {
                if (group == 0x280) {
                    quantity = r.readU32().toInt()
                } else {
                    quantity = r.readU16()
                    if (group == 0x400) {
                        r.readUtf8String() // trade label
                    } else {
                        if (ItemTypeMasks.etcCarriesPlusByte(typeFlags)) {
                            plus = r.readU8()
                        }
                        if ((group == 0x700 && sub == 0x1000) || ItemTypeMasks.isPetGearRef(refObjId)) {
                            skipMagicOptions()
                        }
                    }
                }
            }
            0x40 -> {
                when (group) {
                    0x100 -> r.readU32() // transformRefObjId
                    0x180 -> quantity = r.readU32().toInt() // Magic Cube StoredItemCount
                    0x80 -> {
                        val st = r.readU8()
                        summonState = st
                        if (st in 2..4) {
                            val summonedObjId = r.readU32().toInt()
                            val petObj = registry.objects[summonedObjId]
                            val petBand = (petObj?.tidWord ?: 0) ushr 11
                            val isPickup = if (petObj != null) petBand == 4 else sub == 0x1000
                            summonName = r.readUtf8String()
                            if (isPickup) {
                                r.readI32() // remainingSeconds
                            }
                            val rentalCount = r.readU8()
                            repeat(rentalCount) {
                                val kind = r.readU8()
                                r.readU32() // rental id
                                r.readI32() // seconds
                                if (kind == 5) {
                                    r.readU32() // tag
                                    r.readU8() // flag
                                }
                            }
                        }
                    }
                }
            }
        }

        return DecodedInventoryItem(
            slot = slot,
            refObjId = refObjId,
            typeFlags = typeFlags,
            name = name,
            codename = codename,
            quantity = quantity.coerceAtLeast(1),
            plus = plus,
            durability = durability,
            summonState = summonState,
            summonName = summonName,
        ) to r.offset
    }

    fun decodeItemUseResponse(payload: ByteArray): ProtocolEvent.ItemUseAnswered? {
        if (payload.isEmpty()) return null
        if (payload[0].toInt() == 2) {
            return ProtocolEvent.ItemUseAnswered(ok = false, slot = -1, remainingQuantity = 0, typeFlags = 0)
        }
        if (payload[0].toInt() != 1 || payload.size != 6) return null
        val r = BinaryReader(payload, 1)
        return ProtocolEvent.ItemUseAnswered(
            ok = true,
            slot = r.readU8(),
            remainingQuantity = r.readU16(),
            typeFlags = r.readU16(),
        )
    }

    fun decodeItemMoveResponse(payload: ByteArray, registry: WorldReferenceRegistry): List<ProtocolEvent> {
        if (payload.size < 2 || payload[0].toInt() != 1) return emptyList()
        val moveType = payload[1].toInt() and 0xFF
        val events = mutableListOf<ProtocolEvent>()
        val r = BinaryReader(payload, 2)
        when (moveType) {
            0 -> {
                if (payload.size >= 7) {
                    val src = r.readU8()
                    val dst = r.readU8()
                    val qty = r.readU16()
                    events += ProtocolEvent.InventorySlotsMoved(src, dst, qty)
                }
            }
            0x02 -> {
                if (payload.size >= 4) {
                    val bagSlot = r.readU8()
                    val storageSlot = r.readU8()
                    events += ProtocolEvent.StorageDeposited(bagSlot, storageSlot)
                }
            }
            0x06, 0x1C -> {
                val slot = r.readU8()
                if (slot != 254 && r.remaining >= 4) {
                    val (item, _) = decodeInventoryItemAt(payload, r.offset, slot, registry)
                    events += ProtocolEvent.InventorySlotUpdated(slot, item)
                }
            }
            0x09 -> {
                if (payload.size == 10) {
                    val slot = r.readU8()
                    val qty = r.readU16()
                    events += ProtocolEvent.InventoryItemSold(slot, qty)
                }
            }
        }
        return events
    }

    fun decodeDurabilityUpdate(payload: ByteArray): ProtocolEvent.DurabilityUpdated? {
        if (payload.size != 5) return null
        val r = BinaryReader(payload)
        return ProtocolEvent.DurabilityUpdated(slot = r.readU8(), durability = r.readI32())
    }

    fun decodeAmmoUpdate(payload: ByteArray): ProtocolEvent.AmmoUpdated? {
        if (payload.size != 2) return null
        return ProtocolEvent.AmmoUpdated(quantity = BinaryReader(payload).readU16())
    }

    fun decodeTargetSelectResult(payload: ByteArray): ProtocolEvent.TargetSelected? {
        if (payload.size < 5) return null
        if (payload[0].toInt() != 1) {
            return ProtocolEvent.TargetSelected(ok = false, gid = 0L, hp = null)
        }
        val r = BinaryReader(payload, 1)
        val gid = r.readU32()
        val hp = if (payload.size == 14 && r.readU8() == 1) r.readU32() else null
        return ProtocolEvent.TargetSelected(ok = true, gid = gid, hp = hp)
    }

    fun decodeSkillCastResult(payload: ByteArray): ProtocolEvent.SkillCastAnswered? {
        if (payload.isEmpty()) return null
        if (payload[0].toInt() != 1) {
            return ProtocolEvent.SkillCastAnswered(ok = false, skillId = null, casterGid = null, targetGid = null)
        }
        if (payload.size < 11) {
            return ProtocolEvent.SkillCastAnswered(ok = true, skillId = null, casterGid = null, targetGid = null)
        }
        val r = BinaryReader(payload, 3)
        val casterGid = r.readU32()
        val skillId = r.readU32().toInt()
        val targetGid = if (r.remaining >= 4) r.readU32() else null
        return ProtocolEvent.SkillCastAnswered(ok = true, skillId = skillId, casterGid = casterGid, targetGid = targetGid)
    }

    fun decodeCosRecordCreate(
        payload: ByteArray,
        registry: WorldReferenceRegistry,
    ): ProtocolEvent.CosRecordCreated? {
        if (payload.size < 16) return null
        val r = BinaryReader(payload)
        val gid = r.readU32()
        val refObjId = r.readU32().toInt()
        val obj = registry.objects[refObjId] ?: return null
        val band = (obj.tidWord ushr 11) and 31
        val hp = r.readU32()
        val mp = r.readU32()
        var satiety = 0
        var name = obj.name ?: "Pet"
        if (band == 3) {
            r.readU32(); r.readU32() // exp low/high
            r.readU8() // level
            satiety = r.readU16()
        }
        if (band == 3 || band == 4) {
            r.readU32() // commandMode
            name = r.readUtf8String().ifBlank { name }
        }
        val status = r.readU8()
        if (status != 0) {
            val count = r.readU8()
            repeat(count) {
                r.readU8() // slot
                val (_, nextOffset) = decodeInventoryItemAt(payload, r.offset, 0, registry)
                val skipCount = nextOffset - r.offset
                if (skipCount > 0) r.skip(skipCount)
            }
        }
        val dead = if (band != 1 && band != 5 && band != 6 && r.remaining >= 4) {
            r.readU32() != 0L
        } else {
            false
        }
        val inventorySlot = if ((band == 3 || band == 4) && r.remaining >= 1) r.readU8() else null
        return ProtocolEvent.CosRecordCreated(
            gid = gid,
            refObjId = refObjId,
            band = band,
            name = name,
            hp = hp,
            mp = mp,
            satiety = satiety,
            dead = dead,
            inventorySlot = inventorySlot,
        )
    }

    fun decodeStorageList(
        payload: ByteArray,
        registry: WorldReferenceRegistry,
    ): ProtocolEvent.StorageLoaded? {
        if (payload.size < 2) return null
        val r = BinaryReader(payload)
        val capacity = r.readU8()
        val count = r.readU8()
        val occupied = HashSet<Int>(count)
        repeat(count) {
            if (r.remaining < 5) return@repeat
            val slot = r.readU8()
            occupied += slot
            val (_, nextOffset) = decodeInventoryItemAt(payload, r.offset, slot, registry)
            val advance = nextOffset - r.offset
            if (advance > 0) r.skip(advance)
        }
        return ProtocolEvent.StorageLoaded(capacity = capacity, occupiedSlots = occupied)
    }

    fun decodeShopCatalogControl(payload: ByteArray): ProtocolEvent.ShopCatalogLoaded? {
        val obj = json.parseToJsonElement(String(payload, Charsets.UTF_8)).jsonObject
        val npc = obj["npc"]?.jsonPrimitive?.longOrNull ?: return null
        val name = obj["name"]?.jsonPrimitive?.content ?: "NPC"
        val rawOffers = obj["offers"]?.jsonArray ?: return ProtocolEvent.ShopCatalogLoaded(npc, name, emptyList())
        val offers = rawOffers.mapNotNull { el ->
            val o = el.jsonObject
            val tab = o["tab"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val slot = o["slot"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val refObjId = o["refObjId"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val offerName = o["name"]?.jsonPrimitive?.content ?: "Item#$refObjId"
            val price = o["price"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            val maxStack = o["maxStack"]?.jsonPrimitive?.intOrNull ?: 1
            DecodedShopOffer(tab = tab, slot = slot, refObjId = refObjId, name = offerName, price = price, maxStack = maxStack)
        }
        return ProtocolEvent.ShopCatalogLoaded(npcGid = npc, npcName = name, offers = offers)
    }

    fun decodeShopInventoryControl(
        payload: ByteArray,
        registry: WorldReferenceRegistry,
    ): ProtocolEvent.ShopItemsDelivered? {
        val obj = json.parseToJsonElement(String(payload, Charsets.UTF_8)).jsonObject
        val itemsEl = obj["items"]?.jsonArray ?: return null
        val parsed = itemsEl.mapNotNull { el ->
            val row = el.jsonObject
            val slot = row["slot"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val refObjId = row["refObjId"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val bodyArr = row["body"]?.jsonArray ?: return@mapNotNull null
            val bodyInts = bodyArr.mapNotNull { it.jsonPrimitive.intOrNull }
            decodeInventoryItemRow(BootstrapItemRowDto(slot, refObjId, bodyInts), registry)
        }
        return ProtocolEvent.ShopItemsDelivered(parsed)
    }

    fun decodeLocalLatch(payload: ByteArray): Pair<Long, Long> {
        if (payload.size != 8) throw ProtocolDecodeException("Invalid 0x32A6 length: ${payload.size}")
        val r = BinaryReader(payload)
        val gid = r.readU32()
        val serverClock = r.readU32()
        if (gid == 0L) throw ProtocolDecodeException("Invalid local gid 0 in 0x32A6")
        return gid to serverClock
    }

    fun decodeDespawn(payload: ByteArray): Long {
        if (payload.size != 4) throw ProtocolDecodeException("Invalid 0x36AB length: ${payload.size}")
        return BinaryReader(payload).readU32()
    }

    fun decodeVitals(payload: ByteArray): DecodedVitals {
        val r = BinaryReader(payload)
        val gid = r.readU32()
        val sourceFlags = r.readU16()
        val flags = r.readU8()
        val hp = if ((flags and 1) != 0) r.readU32() else null
        val mp = if ((flags and 2) != 0) r.readU32() else null
        val satiety = if ((flags and 8) != 0) r.readU16() else null
        val abnormal = if ((flags and 4) != 0) r.readU32() else null
        if (abnormal != null) {
            for (bitIdx in 0 until 32) {
                val bit = 1L shl bitIdx
                if ((abnormal and bit) != 0L && (bit and ABNORMAL_LEVEL_MASK) != 0L) {
                    r.readU8()
                }
            }
        }
        return DecodedVitals(
            gid = gid,
            sourceFlags = sourceFlags,
            hp = hp,
            mp = mp,
            satiety = satiety,
            abnormal = abnormal,
        )
    }

    fun decodeStateRefresh(payload: ByteArray): Triple<Long, Int, Int> {
        if (payload.size != 6) throw ProtocolDecodeException("Invalid 0x3122 length: ${payload.size}")
        val r = BinaryReader(payload)
        return Triple(r.readU32(), r.readU8(), r.readU8())
    }

    fun decodeMovementSpeeds(payload: ByteArray): Triple<Long, Float, Float> {
        if (payload.size != 12) throw ProtocolDecodeException("Invalid 0x376F length: ${payload.size}")
        val r = BinaryReader(payload)
        return Triple(r.readU32(), r.readF32(), r.readF32())
    }

    fun decodePositionUpdate(opcode: Int, payload: ByteArray): ProtocolEvent.PositionCorrected {
        if (payload.size != 20) throw ProtocolDecodeException("Invalid position frame size: ${payload.size}")
        val r = BinaryReader(payload)
        return if (opcode == Opcodes.OBJECT_SOURCE_CORRECTION) {
            val gid = r.readU32()
            val point = WorldPoint(
                regionId = r.readU16(),
                x = r.readF32(),
                y = r.readF32(),
                z = r.readF32(),
                heading = r.readU16(),
            )
            ProtocolEvent.PositionCorrected(gid = gid, point = point, hardReset = true)
        } else {
            val point = WorldPoint(
                regionId = r.readU16(),
                x = r.readF32(),
                y = r.readF32(),
                z = r.readF32(),
                heading = r.readU16(),
            )
            val gid = r.readU32()
            ProtocolEvent.PositionCorrected(gid = gid, point = point, hardReset = false)
        }
    }

    fun decodeNativeMovement(payload: ByteArray): DecodedMovement {
        if (payload.size < 9) throw ProtocolDecodeException("Truncated 0xB738 movement: ${payload.size}")
        val r = BinaryReader(payload)
        val gid = r.readU32()
        val mode = r.readU8()
        if (mode == 0) {
            r.readU8() // angular flag
            val heading = r.readU16()
            val sourced = r.readU8() == 1
            val from = if (sourced) {
                WorldPoint(
                    regionId = r.readU16(),
                    x = r.readF32(),
                    y = r.readF32(),
                    z = r.readF32(),
                    heading = heading,
                )
            } else {
                null
            }
            return DecodedMovement(
                gid = gid,
                kind = if (sourced) "direction" else "keep",
                from = from,
                to = from,
                heading = heading,
            )
        }
        if (mode != 1) throw ProtocolDecodeException("Unsupported movement mode $mode")
        val toRegion = r.readU16()
        val toX = r.readI16().toFloat()
        val toY = r.readI16().toFloat()
        val toZ = r.readI16().toFloat()
        val sourced = r.readU8() == 1
        val from = if (sourced) {
            WorldPoint(
                regionId = r.readU16(),
                x = r.readF32(),
                y = r.readF32(),
                z = r.readF32(),
            )
        } else {
            null
        }
        return DecodedMovement(
            gid = gid,
            kind = "destination",
            from = from,
            to = WorldPoint(regionId = toRegion, x = toX, y = toY, z = toZ),
            heading = null,
        )
    }

    fun decodePointsUpdate(payload: ByteArray): ProtocolEvent.PointsUpdated? {
        if (payload.isEmpty()) return null
        val r = BinaryReader(payload)
        return when (r.readU8()) {
            1 -> {
                if (payload.size != 10) return null
                val balance = r.readU64()
                val notify = r.readU8() != 0
                ProtocolEvent.PointsUpdated(gold = balance, notify = notify)
            }
            2 -> {
                if (payload.size != 6) return null
                val sp = r.readU32()
                val notify = r.readU8() != 0
                ProtocolEvent.PointsUpdated(skillPoints = sp, notify = notify)
            }
            3 -> {
                if (payload.size != 3) return null
                val stats = r.readU16()
                ProtocolEvent.PointsUpdated(statPoints = stats)
            }
            else -> null
        }
    }

    fun decodeChatBroadcast(payload: ByteArray): ProtocolEvent.ChatReceived? {
        if (payload.isEmpty()) return null
        val r = BinaryReader(payload)
        val wireChannel = r.readU8()
        var senderGid: Long? = null
        var sender = ""
        val channel = if (wireChannel in setOf(0x80, 0x81, 0x82)) 7 else wireChannel
        when (channel) {
            1, 3 -> senderGid = r.readU32()
            2, 4, 5, 6, 11, 20 -> sender = r.readUtf8String()
            7 -> Unit
            else -> return null
        }
        if (r.remaining < 2) return null
        val charLen = r.readU16().coerceAtMost(256)
        if (r.remaining < charLen * 2) return null
        val text = r.readUtf16LeString(charLen)
        return ProtocolEvent.ChatReceived(channel = channel, sender = sender, senderGid = senderGid, text = text)
    }

    fun decodeSpawn(
        payload: ByteArray,
        appear: Boolean,
        registry: WorldReferenceRegistry,
    ): DecodedEntity? {
        if (payload.size < 4) throw ProtocolDecodeException("Truncated spawn frame")
        val r = BinaryReader(payload)
        val refObjId = r.readU32().toInt()
        if (refObjId == DYNAMIC_OBJECT_REF) {
            return null // Skill/dynamic visual object; not needed for 2D radar or bot
        }
        val ref = registry.objects[refObjId]
        if (ref?.kind == "teleport") {
            if (payload.size != 24) throw ProtocolDecodeException("Invalid teleport spawn size: ${payload.size}")
            val gid = r.readU32()
            val regionId = r.readU16()
            val x = r.readF32()
            val y = r.readF32()
            val z = r.readF32()
            val heading = r.readU16()
            return DecodedEntity(
                gid = gid,
                refObjId = refObjId,
                kind = "teleport",
                name = ref.name?.takeIf { it.isNotBlank() } ?: "Teleport",
                level = ref.level,
                maxHp = ref.maxHp,
                point = WorldPoint(regionId, x, y, z, heading),
            )
        }

        val itemRef = registry.items[refObjId]
        if (itemRef != null && (itemRef.typeFlags and 2) == 0 && (itemRef.typeFlags and 0x1C) == 0xC) {
            return decodeGroundItem(payload, itemRef, appear)
        }

        if (ref == null) return null
        if (ref.kind == "player") {
            return decodePeerPlayer(payload, ref, appear, registry)
        }
        if (ref.kind !in setOf("npc", "monster", "cos", "structure")) {
            return null
        }
        return decodeCharacterSpawn(payload, ref, appear, registry)
    }

    private fun decodeGroundItem(
        payload: ByteArray,
        itemRef: RefItemDto,
        appear: Boolean,
    ): DecodedEntity {
        val r = BinaryReader(payload)
        val refObjId = r.readU32().toInt()
        val typeFlags = itemRef.typeFlags
        val band = typeFlags and 0x60
        val group = typeFlags and 0x780
        var goldAmount = 0L
        var label = itemRef.name?.takeIf { it.isNotBlank() } ?: itemRef.codename ?: "Drop#$refObjId"

        if (band == 0x20) {
            r.readU8() // plus
        } else if (band == 0x60 && (group == 0x400 || group == 0x480)) {
            val suffix = r.readWin1252String()
            if (suffix.isNotEmpty()) label = "$label ($suffix)"
        } else if (band == 0x60 && group == 0x280) {
            goldAmount = r.readU32()
            if (goldAmount > 0) label = "$goldAmount Gold"
        }

        val gid = r.readU32()
        val regionId = r.readU16()
        val x = r.readF32()
        val y = r.readF32()
        val z = r.readF32()
        val heading = r.readU16()
        val hasOwner = r.readU8() != 0
        if (hasOwner) r.readU32() // ownerJid
        r.readU8() // tint
        if (appear && r.remaining > 0) {
            val appearFlag = r.readU8()
            if (appearFlag == 5 || appearFlag == 6) {
                if (r.remaining >= 4) r.readU32()
            }
        }
        return DecodedEntity(
            gid = gid,
            refObjId = refObjId,
            kind = "ground-item",
            name = label,
            level = 0,
            maxHp = 0L,
            point = WorldPoint(regionId, x, y, z, heading),
            goldAmount = goldAmount,
            typeFlags = typeFlags,
        )
    }

    private fun decodePeerPlayer(
        payload: ByteArray,
        ref: RefObjDto,
        appear: Boolean,
        registry: WorldReferenceRegistry,
    ): DecodedEntity {
        val r = BinaryReader(payload)
        val refObjId = r.readU32().toInt()
        r.readU8() // bodyShape
        r.readU8() // visualFlags

        var slot8TypeFlags: Int? = null
        repeat(2) { listIndex ->
            val avatar = listIndex == 1
            r.readU8() // unknown byte
            val count = r.readU8()
            repeat(count) {
                val itemId = r.readU32().toInt()
                val typeFlags = registry.items[itemId]?.typeFlags
                    ?: throw ProtocolDecodeException("Unknown peer equipment refObjId=$itemId")
                val inEquipBand = (typeFlags and 2) == 0 && (typeFlags and 0x1C) == 0xC && (typeFlags and 0x60) == 0x20
                if (inEquipBand && (!avatar || (typeFlags and 0x780) == 0x680)) {
                    r.readU8() // plus
                }
                if (!avatar && inEquipBand && ((typeFlags ushr 7) and 15) == 7) {
                    slot8TypeFlags = typeFlags
                }
            }
        }

        if (r.readU8() != 0) {
            val skinRefId = r.readU32().toInt()
            val skinTid = registry.objects[skinRefId]?.tidWord ?: 0
            val isPlayerSkin = (skinTid and 2) != 0 && (skinTid and 0x1C) == 4 && (skinTid and 0x60) == 0x20
            if (isPlayerSkin) {
                r.readU8()
                val n = r.readU8()
                repeat(n) { r.readU32() }
            }
        }

        val gid = r.readU32()
        val regionId = r.readU16()
        val x = r.readF32()
        val y = r.readF32()
        val z = r.readF32()
        val heading = r.readU16()
        val moving = r.readU8() != 0
        val movementMode = r.readU8()
        val destPoint = if (moving) {
            WorldPoint(
                regionId = r.readU16(),
                x = r.readI16().toFloat(),
                y = r.readI16().toFloat(),
                z = r.readI16().toFloat(),
                heading = heading,
            )
        } else {
            r.skip(3)
            null
        }
        val life = r.readU8()
        r.readU8() // motion
        val status = r.readU8()
        val walkSpeed = r.readF32()
        val runSpeed = r.readF32()
        r.readF32() // scaleDenom
        skipSpawnSkills(r, registry)

        val name = r.readAsciiBytesString().ifBlank { ref.name ?: "Player" }
        r.readU8() // jobType
        r.readU8() // jobGrade
        r.readU8() // appearance
        val ride = r.readU8()
        r.readU8() // appearance2
        if (ride == 1) r.readU32() // mountedOn
        r.readU8() // appearance3
        val titleMode = r.readU8()
        r.readU8() // appearance4
        r.readAsciiBytesString() // guildName

        val hold = slot8TypeFlags
        if (hold == null || (hold and 0xF800) !in listOf(0x800, 0x1000, 0x1800)) {
            r.readU32() // guildId
            r.readAsciiBytesString() // guildGrantName
            r.readU32(); r.readU32(); r.readU32() // crests
            r.readU8() // guildWarTeam
        }
        if (titleMode == 4) {
            val titleLen = r.readI16()
            if (titleLen > 0) r.readUtf16LeString(titleLen)
            r.readU32()
        }
        r.readU8() // actionProgress
        r.readU8() // arenaTeam
        if (appear && r.remaining > 0) r.readU8()

        return DecodedEntity(
            gid = gid,
            refObjId = refObjId,
            kind = "player",
            name = name,
            level = ref.level,
            maxHp = ref.maxHp,
            point = WorldPoint(regionId, x, y, z, heading),
            walkSpeed = walkSpeed,
            runSpeed = runSpeed,
            lifeState = life,
            movementMode = movementMode,
            statusByte = status,
            movingDestination = destPoint,
        )
    }

    private fun decodeCharacterSpawn(
        payload: ByteArray,
        ref: RefObjDto,
        appear: Boolean,
        registry: WorldReferenceRegistry,
    ): DecodedEntity {
        val r = BinaryReader(payload)
        val refObjId = r.readU32().toInt()
        if (ref.kind == "structure") {
            r.readU32(); r.readU32(); r.readU16()
        }
        val gid = r.readU32()
        val regionId = r.readU16()
        val x = r.readF32()
        val y = r.readF32()
        val z = r.readF32()
        val heading = r.readU16()

        val moving = r.readU8() != 0
        val movementMode = r.readU8()
        val destPoint = if (moving) {
            WorldPoint(
                regionId = r.readU16(),
                x = r.readI16().toFloat(),
                y = r.readI16().toFloat(),
                z = r.readI16().toFloat(),
                heading = heading,
            )
        } else {
            r.skip(3)
            null
        }

        val life = r.readU8()
        r.readU8() // motion
        val status = r.readU8()
        val walkSpeed = r.readF32()
        val runSpeed = r.readF32()
        r.readF32() // scale
        skipSpawnSkills(r, registry)

        val mask = r.readU8()
        var name = if ((mask and 1) != 0) r.readUtf8String() else ""
        if ((mask and 2) != 0) r.readU32() // attackFlags

        // Guard NPC
        if (ref.kind == "npc" && (ref.tidWord and 0x7FC) == 0x244) {
            r.readU32() // guildId
            r.readUtf8String() // guildName
        }

        var ownerName: String? = null
        var ownerGid: Long? = null
        var rarity = 0

        if (ref.kind == "cos") {
            val band = ref.tidWord ushr 11
            if (band in 2..6) {
                if (band == 3 || band == 4) name = r.readUtf8String()
                ownerName = r.readUtf8String()
                if (band != 6) {
                    r.readU8() // holdType
                    if (band != 4) r.readU8() // pvpState
                }
            }
            if (band == 5) r.readU32() // cosAppearanceRefObjId
            if (band != 1) ownerGid = r.readU32()
        } else if (ref.kind == "structure" && (ref.tidWord ushr 11) == 5) {
            val guildId = r.readU32()
            if (guildId != 0L) r.readUtf8String()
        } else if (ref.kind == "monster") {
            val grade = r.readU8()
            rarity = grade and 15
            if ((ref.tidWord and 0x7FE) == 0xC6 && (ref.tidWord and 0xF800) in listOf(0x1000, 0x1800)) {
                r.readU8() // tradeVariant
            }
        }
        if (appear && r.remaining > 0) r.readU8()

        val displayName = name.ifBlank { ref.name?.takeIf { it.isNotBlank() } ?: ref.codename ?: "${ref.kind}#$refObjId" }
        return DecodedEntity(
            gid = gid,
            refObjId = refObjId,
            kind = ref.kind,
            name = displayName,
            level = ref.level,
            maxHp = ref.maxHp,
            point = WorldPoint(regionId, x, y, z, heading),
            walkSpeed = walkSpeed,
            runSpeed = runSpeed,
            lifeState = life,
            movementMode = movementMode,
            statusByte = status,
            rarity = rarity,
            ownerName = ownerName,
            ownerGid = ownerGid,
            movingDestination = destPoint,
        )
    }

    private fun skipSpawnSkills(r: BinaryReader, registry: WorldReferenceRegistry) {
        val count = r.readU8()
        repeat(count) {
            val id = r.readU32().toInt()
            val skill = registry.skills[id]
                ?: throw ProtocolDecodeException("Missing spawn skill ref id=$id")
            if (skill.token) r.skip(4)
            if (skill.status) r.skip(1)
        }
    }
}

class ObjectListAssembler(
    private val registry: WorldReferenceRegistry,
) {
    private var active = false
    private var mode = 0
    private var remaining = 0
    private val spawns = ArrayList<DecodedEntity>(64)
    private val despawns = ArrayList<Long>(64)
    private var removalTail = ByteArray(0)
    private val warnings = ArrayList<String>()

    fun isActive(): Boolean = active

    fun start(payload: ByteArray) {
        if (payload.size != 3) throw ProtocolDecodeException("Invalid 0x30CB size: ${payload.size}")
        val r = BinaryReader(payload)
        mode = r.readU8()
        if (mode != 1 && mode != 2) throw ProtocolDecodeException("Invalid 0x30CB mode: $mode")
        remaining = r.readU16()
        active = true
        spawns.clear()
        despawns.clear()
        removalTail = ByteArray(0)
        warnings.clear()
    }

    fun chunk(payload: ByteArray) {
        if (!active) return
        if (mode == 2) {
            val combined = ByteArray(removalTail.size + payload.size)
            System.arraycopy(removalTail, 0, combined, 0, removalTail.size)
            System.arraycopy(payload, 0, combined, removalTail.size, payload.size)
            val count = combined.size / 4
            val r = BinaryReader(combined)
            repeat(count) {
                despawns += r.readU32()
            }
            remaining -= count
            removalTail = combined.copyOfRange(count * 4, combined.size)
            return
        }
        if (remaining <= 0) return
        remaining--
        try {
            val decoded = WorldPacketDecoders.decodeSpawn(payload, appear = false, registry = registry)
            if (decoded != null) spawns += decoded
        } catch (t: Throwable) {
            warnings += "List spawn skipped (${payload.size}B): ${t.message}"
        }
    }

    fun finalizeList(): Triple<List<DecodedEntity>, List<Long>, List<String>> {
        if (!active) throw ProtocolDecodeException("Unexpected 0x330A without 0x30CB")
        val outSpawns = spawns.toList()
        val outDespawns = despawns.toList()
        val outWarnings = warnings.toList()
        reset()
        return Triple(outSpawns, outDespawns, outWarnings)
    }

    fun reset() {
        active = false
        mode = 0
        remaining = 0
        spawns.clear()
        despawns.clear()
        removalTail = ByteArray(0)
        warnings.clear()
    }
}
