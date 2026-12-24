package com.opensro.mobile.session

import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigInteger

/** Snapshot of the in-page NIX bot, read every few seconds through `window.SROLean`. */
data class BotTelemetry(
    val botLoaded: Boolean = false,
    val botVersion: String = "",
    val inWorld: Boolean = false,
    val charName: String = "",
    val level: Int = 0,
    val gold: BigInteger = BigInteger.ZERO,
    val running: Boolean = false,
    val mode: String = "idle",
    val stateText: String = "Not in world",
    val targetName: String = "",
    val spotSummary: String = "",
    val currentTown: String = "",
    val freeBag: Int = 0,
    val hpPct: Int = -1,
    val mpPct: Int = -1,
    val sessionMs: Long = 0,
    val sessionGold: BigInteger = BigInteger.ZERO,
    val sessionXp: BigInteger = BigInteger.ZERO,
    val kills: Int = 0,
    val deaths: Int = 0,
    val items: Int = 0,
    val sox: Int = 0,
    /** Latest NIX toast (its own panel messages, e.g. why Start was refused); seq increases per toast. */
    val toastSeq: Int = 0,
    val toastMessage: String = "",
    val toastLevel: String = "",
    /** NIX blocks hunting until the player restores or accepts gear after an interrupted buff swap. */
    val gearReview: Boolean = false,
    val gearMessage: String = "",
) {
    val isDead: Boolean get() = stateText.equals("Dead", ignoreCase = true)

    /** Per-hour rate over the bot's own active session clock; null until 1 minute of data. */
    fun perHour(value: BigInteger): BigInteger? {
        if (sessionMs < 60_000) return null
        return value.multiply(BigInteger.valueOf(3_600_000)).divide(BigInteger.valueOf(sessionMs))
    }

    fun killsPerHour(): Int? = perHour(BigInteger.valueOf(kills.toLong()))?.toInt()

    companion object {
        /** Read-only probe; never mutates bot state. */
        const val PROBE_JS: String = """(function(){try{
var L=window.SROLean;if(!L)return JSON.stringify({loaded:false});
var s={};try{s=L.goldFarm?L.goldFarm.status():{};}catch(e){}
var ss=(L.stats&&L.stats.session)||{};
var me=null;try{me=(L.world&&L.world.inWorld&&L.world.inWorld()&&L.world.me)?L.world.me():null;}catch(e){}
var run=!!s.running;try{if(L.mobile)run=!!L.mobile.running();}catch(e){}
var toast=null;try{toast=(L.mobile&&L.mobile.lastToast)?L.mobile.lastToast():null;}catch(e){}
var gear=false,gearMsg='';try{if(L.mobile&&L.mobile.gearReview){gear=!!L.mobile.gearReview();gearMsg=gear?String(L.mobile.gearMessage()):'';}}catch(e){}
return JSON.stringify({loaded:true,version:String(L.version||''),status:s,
session:{ms:Number(ss.ms||0),xp:String(ss.xp||0),gold:String(ss.gold||0),kills:Number(ss.kills||0),deaths:Number(ss.deaths||0),items:Number(ss.items||0),sox:Number(ss.sox||0)},
hp:(me&&me.hpPct!=null)?Number(me.hpPct):-1,mp:(me&&me.mpPct!=null)?Number(me.mpPct):-1,running:run,toast:toast,gearReview:gear,gearMessage:gearMsg});
}catch(e){return JSON.stringify({loaded:false,error:String(e)});}})()"""

        /**
         * Parses the value handed back by `WebView.evaluateJavascript`, which is the
         * JSON encoding of the string our probe returned (i.e. doubly encoded).
         */
        fun parse(raw: String?): BotTelemetry? {
            val json = unwrap(raw) ?: return null
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
            if (!root.optBoolean("loaded", false)) return BotTelemetry()
            val status = root.optJSONObject("status") ?: JSONObject()
            val session = root.optJSONObject("session") ?: JSONObject()
            val toast = root.optJSONObject("toast")
            return BotTelemetry(
                botLoaded = true,
                botVersion = root.optString("version"),
                inWorld = status.optBoolean("inWorld", false),
                charName = status.optString("charName"),
                level = status.optInt("level", 0),
                gold = bigInt(status.opt("gold")),
                running = root.optBoolean("running", status.optBoolean("running", false)),
                mode = status.optString("mode", "idle"),
                stateText = status.optString("stateText", "Idle"),
                targetName = status.optString("targetName"),
                spotSummary = status.optString("spotSummary"),
                currentTown = status.optString("currentTown"),
                freeBag = status.optInt("freeBag", 0),
                hpPct = root.optDouble("hp", -1.0).let { if (it.isNaN()) -1 else it.toInt().coerceIn(-1, 100) },
                mpPct = root.optDouble("mp", -1.0).let { if (it.isNaN()) -1 else it.toInt().coerceIn(-1, 100) },
                sessionMs = session.optLong("ms", 0),
                sessionGold = bigInt(session.opt("gold")),
                sessionXp = bigInt(session.opt("xp")),
                kills = session.optInt("kills", 0),
                deaths = session.optInt("deaths", 0),
                items = session.optInt("items", 0),
                sox = session.optInt("sox", 0),
                toastSeq = toast?.optInt("seq", 0) ?: 0,
                toastMessage = toast?.optString("message").orEmpty(),
                toastLevel = toast?.optString("level").orEmpty(),
                gearReview = root.optBoolean("gearReview", false),
                gearMessage = root.optString("gearMessage"),
            )
        }

        internal fun unwrap(raw: String?): String? {
            if (raw.isNullOrBlank() || raw == "null") return null
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) return trimmed
            return runCatching { JSONTokener(trimmed).nextValue() as? String }.getOrNull()
        }

        private fun bigInt(value: Any?): BigInteger {
            val text = value?.toString()?.trim().orEmpty()
            if (text.isEmpty() || !text.all { it.isDigit() }) return BigInteger.ZERO
            return runCatching { BigInteger(text) }.getOrDefault(BigInteger.ZERO)
        }
    }
}
