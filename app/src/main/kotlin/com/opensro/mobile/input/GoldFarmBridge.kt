package com.opensro.mobile.input

import com.opensro.mobile.model.BotActionFeedback
import com.opensro.mobile.model.BotLiveStatus
import com.opensro.mobile.model.FarmSpotInfo
import com.opensro.mobile.model.MonsterArea
import com.opensro.mobile.model.MonsterAtlasState
import com.opensro.mobile.model.MonsterInfo
import com.opensro.mobile.model.NearbyMobInfo

object GoldFarmBridge {
    fun statusJs(): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.status()", fallbackJson = "null")

    fun nearbyMobsJs(): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.nearbyMobs()", fallbackJson = "[]")

    fun findSpotsJs(
        targetLevel: Int,
        townKey: String,
        limit: Int = 12,
    ): String {
        val safeTown = escapeJsString(townKey)
        return wrapGoldFarmCall(
            callExpr = "window.SROLean.goldFarm.findSpots($targetLevel,\"$safeTown\",$limit)",
            fallbackJson = "[]",
        )
    }

    fun startGoldFarmJs(
        spot: FarmSpotInfo,
        mobName: String,
        sellGear: Boolean,
        limitLevelBand: Boolean,
    ): String {
        val safeMob = escapeJsString(mobName)
        val args = "{regionId:${spot.regionId},x:${spot.x},y:${spot.y},z:${spot.z}," +
            "targetLevel:${spot.level},mobName:\"$safeMob\",sellGear:$sellGear,limitLevelBand:$limitLevelBand}"
        return wrapGoldFarmAction("window.SROLean.goldFarm.startGoldFarm($args)")
    }

    fun farmHereForMobJs(
        mobName: String,
        sellGear: Boolean,
    ): String {
        val safeMob = escapeJsString(mobName)
        return wrapGoldFarmAction(
            "window.SROLean.goldFarm.farmHereForMob(\"$safeMob\",$sellGear)",
        )
    }

    fun toggleMobIncludeJs(mobName: String): String {
        val safeMob = escapeJsString(mobName)
        return wrapGoldFarmCall(
            callExpr = "window.SROLean.goldFarm.toggleMobInclude(\"$safeMob\")",
            fallbackJson = "null",
        )
    }

    fun toggleMobExcludeJs(mobName: String): String {
        val safeMob = escapeJsString(mobName)
        return wrapGoldFarmCall(
            callExpr = "window.SROLean.goldFarm.toggleMobExclude(\"$safeMob\")",
            fallbackJson = "null",
        )
    }

    fun clearMobFilterJs(): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.clearMobFilter()", fallbackJson = "null")

    fun monsterAtlasJs(): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.monsterAtlas()", fallbackJson = "null")

    fun monstersJs(query: String, limit: Int = 60): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.monsters(\"${escapeJsString(query)}\",0,$limit)", fallbackJson = "[]")

    fun monsterAreasJs(id: Int, limit: Int = 5): String =
        wrapGoldFarmCall("window.SROLean.goldFarm.monsterAreas($id,$limit)", fallbackJson = "[]")

    fun huntMonsterJs(id: Int, areaIndex: Int, sellGear: Boolean): String =
        wrapGoldFarmAction("window.SROLean.goldFarm.huntMonster($id,$areaIndex,{sellGear:$sellGear})")

    fun parseMonsterAtlas(raw: String?): MonsterAtlasState {
        val obj = parseJsonObject(raw) ?: return MonsterAtlasState(error = "Open the game with NIX Bot enabled first.")
        return MonsterAtlasState(
            ready = obj.bool("ready"),
            loading = obj.bool("loading"),
            error = obj.str("error"),
            count = obj.int("count"),
            hunting = obj.str("hunting"),
        )
    }

    fun parseMonsters(raw: String?): List<MonsterInfo> =
        (parseJsonArray(raw) ?: emptyList()).mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            MonsterInfo(id = obj.int("id"), name = obj.str("name", "Monster"), level = obj.int("level"), spawns = obj.int("spawns"))
        }

    fun parseMonsterAreas(raw: String?): List<MonsterArea> =
        (parseJsonArray(raw) ?: emptyList()).mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            MonsterArea(
                index = obj.int("index"),
                spawns = obj.int("spawns"),
                otherSpawns = obj.int("otherSpawns"),
                danger = obj.int("danger"),
                purityPct = obj.int("purityPct"),
                distM = obj.int("distM", -1),
                radius = obj.int("radius"),
                town = obj.str("town"),
                teleport = obj.str("teleport"),
            )
        }

    fun goToTownJs(): String =
        wrapGoldFarmAction("window.SROLean.goldFarm.goToTown()")

    fun stopBotJs(): String =
        wrapGoldFarmAction("window.SROLean.goldFarm.stop()")

    fun parseStatus(raw: String?): BotLiveStatus? {
        val obj = parseJsonObject(raw) ?: return null
        return BotLiveStatus(
            inWorld = obj.bool("inWorld"),
            charName = obj.str("charName"),
            level = obj.int("level"),
            gold = obj.str("gold", "0"),
            sessionGold = obj.str("sessionGold", "0"),
            freeBag = obj.int("freeBag"),
            running = obj.bool("running"),
            walking = obj.bool("walking"),
            inTownTrip = obj.bool("inTownTrip"),
            mode = obj.str("mode", "idle"),
            targetName = obj.str("targetName"),
            currentTown = obj.str("currentTown"),
            homeTown = obj.str("homeTown"),
            huntInclude = obj.str("huntInclude"),
            huntExclude = obj.str("huntExclude"),
            levelMin = obj.int("levelMin"),
            levelMax = obj.int("levelMax"),
            hasSpot = obj.bool("hasSpot"),
            spotSummary = obj.str("spotSummary", "No spot saved"),
            stateText = obj.str("stateText", "Idle"),
        )
    }

    fun parseNearbyMobs(raw: String?): List<NearbyMobInfo> {
        val list = parseJsonArray(raw) ?: return emptyList()
        return list.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            NearbyMobInfo(
                name = obj.str("name", "Monster"),
                level = obj.int("level"),
                count = obj.int("count", 1),
                minDistM = obj.int("minDistM"),
                regionId = obj.int("regionId"),
                x = obj.int("x"),
                y = obj.int("y"),
                z = obj.int("z"),
                included = obj.bool("included"),
                excluded = obj.bool("excluded"),
            )
        }
    }

    fun parseFarmSpots(raw: String?): List<FarmSpotInfo> {
        val list = parseJsonArray(raw) ?: return emptyList()
        return list.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            FarmSpotInfo(
                regionId = obj.int("regionId"),
                x = obj.int("x"),
                y = obj.int("y"),
                z = obj.int("z"),
                level = obj.int("level"),
                minLevel = obj.int("minLevel"),
                maxLevel = obj.int("maxLevel"),
                spawns = obj.int("spawns"),
                townKey = obj.str("townKey"),
                townName = obj.str("townName", "Wild"),
                distM = obj.int("distM", -1),
            )
        }
    }

    fun parseActionFeedback(raw: String?): BotActionFeedback {
        val obj = parseJsonObject(raw)
            ?: return BotActionFeedback(ok = false, message = "Bot bridge unavailable on this page.")
        return BotActionFeedback(
            ok = obj.bool("ok"),
            message = obj.str("message", "Done."),
        )
    }

    private fun wrapGoldFarmCall(
        callExpr: String,
        fallbackJson: String,
    ): String {
        val escapedFallback = escapeJsString(fallbackJson)
        return "(function(){try{return window.SROLean&&window.SROLean.goldFarm?JSON.stringify($callExpr):\"$escapedFallback\";}catch(e){return \"$escapedFallback\";}})()"
    }

    private fun wrapGoldFarmAction(callExpr: String): String =
        "(function(){try{if(!window.SROLean||!window.SROLean.goldFarm){return JSON.stringify({ok:false,message:\"Open /play with NIX Bot enabled first.\"});}return JSON.stringify($callExpr);}catch(e){return JSON.stringify({ok:false,message:String(e)});}})()"

    private fun escapeJsString(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

    private fun unwrapEvaluateJsPayload(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            val decoded = MiniJsonParser(trimmed).parse() as? String ?: return null
            val inner = decoded.trim()
            if (inner.isEmpty() || inner == "null" || inner == "undefined") return null
            return inner
        }
        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseJsonObject(raw: String?): Map<String, Any?>? {
        val text = unwrapEvaluateJsPayload(raw) ?: return null
        if (!text.startsWith("{")) return null
        return runCatching { MiniJsonParser(text).parse() as? Map<String, Any?> }.getOrNull()
    }

    private fun parseJsonArray(raw: String?): List<Any?>? {
        val text = unwrapEvaluateJsPayload(raw) ?: return null
        if (!text.startsWith("[")) return null
        return runCatching { MiniJsonParser(text).parse() as? List<Any?> }.getOrNull()
    }

    private fun Map<*, *>.str(
        key: String,
        default: String = "",
    ): String = (this[key] as? String) ?: default

    private fun Map<*, *>.bool(
        key: String,
        default: Boolean = false,
    ): Boolean = (this[key] as? Boolean) ?: default

    private fun Map<*, *>.int(
        key: String,
        default: Int = 0,
    ): Int = (this[key] as? Number)?.toInt() ?: default
}

private class MiniJsonParser(
    private val input: String,
) {
    private var pos = 0

    fun parse(): Any? {
        skipWhitespace()
        val value = parseValue()
        skipWhitespace()
        return value
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
        return when (val ch = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected char '$ch' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val result = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return result
        }
        while (pos < input.length) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') {
                throw IllegalArgumentException("Expected ':' at $pos")
            }
            pos++
            val value = parseValue()
            result[key] = value
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
                continue
            }
            if (pos < input.length && input[pos] == '}') {
                pos++
                return result
            }
            throw IllegalArgumentException("Expected ',' or '}' at $pos")
        }
        throw IllegalArgumentException("Unterminated object")
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val result = mutableListOf<Any?>()
        skipWhitespace()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return result
        }
        while (pos < input.length) {
            result.add(parseValue())
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
                continue
            }
            if (pos < input.length && input[pos] == ']') {
                pos++
                return result
            }
            throw IllegalArgumentException("Expected ',' or ']' at $pos")
        }
        throw IllegalArgumentException("Unterminated array")
    }

    private fun parseString(): String {
        if (pos >= input.length || input[pos] != '"') {
            throw IllegalArgumentException("Expected '\"' at $pos")
        }
        pos++
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                when (val esc = input[pos++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape")
                        val hex = input.substring(pos, pos + 4)
                        sb.append(hex.toInt(16).toChar())
                        pos += 4
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseLiteral(
        literal: String,
        value: Any?,
    ): Any? {
        if (!input.startsWith(literal, pos)) {
            throw IllegalArgumentException("Expected '$literal' at $pos")
        }
        pos += literal.length
        return value
    }

    private fun parseNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        while (pos < input.length && input[pos].isDigit()) pos++
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            while (pos < input.length && input[pos].isDigit()) pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            while (pos < input.length && input[pos].isDigit()) pos++
        }
        val numText = input.substring(start, pos)
        return if (isFloat) numText.toDouble() else numText.toLongOrNull() ?: numText.toDouble()
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }
}
