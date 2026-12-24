package com.opensro.mobile.session

import com.opensro.mobile.input.SroInputBridge
import org.json.JSONObject

/**
 * Export / import of the NIX bot's saved data (profiles, hunt settings, routes, UI prefs),
 * which NIX keeps in the game site's localStorage. Saved login credentials
 * (`sroLean:login`) and transient reload state are deliberately never exported.
 */
object NixProfileBackup {
    const val FORMAT = "opensro-mobile-nix-profile"
    const val FORMAT_VERSION = 1

    private val INCLUDED_PREFIXES = listOf("sroBotLean:", "sroAsistan:")
    private val INCLUDED_KEYS = setOf("sroLean:ui")
    private val EXCLUDED_KEYS = setOf("sroLean:login", "sro-lean-reload")

    fun isBackedUpKey(key: String): Boolean =
        key !in EXCLUDED_KEYS && (key in INCLUDED_KEYS || INCLUDED_PREFIXES.any { key.startsWith(it) })

    /** Returns a JSON string: {"ok":true,"data":{...backup...}} or {"ok":false,"message":...}. */
    fun exportJs(): String {
        val prefixes = INCLUDED_PREFIXES.joinToString(",") { SroInputBridge.jsStringLiteral(it) }
        val keys = INCLUDED_KEYS.joinToString(",") { SroInputBridge.jsStringLiteral(it) }
        val excluded = EXCLUDED_KEYS.joinToString(",") { SroInputBridge.jsStringLiteral(it) }
        return """(function(){try{
if(!window.SROLean)return JSON.stringify({ok:false,message:"Open the game with NIX loaded first."});
var P=[$prefixes],K=[$keys],X=[$excluded],out={},n=0;
for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(!k||X.indexOf(k)>=0)continue;
var inc=K.indexOf(k)>=0;for(var j=0;j<P.length&&!inc;j++){if(k.indexOf(P[j])===0)inc=true;}
if(inc){out[k]=localStorage.getItem(k);n++;}}
return JSON.stringify({ok:true,count:n,data:{format:"$FORMAT",version:$FORMAT_VERSION,botVersion:String(window.SROLean.version||""),exportedAt:new Date().toISOString(),keys:out}});
}catch(e){return JSON.stringify({ok:false,message:String(e)});}})()"""
    }

    /** Validates a backup file and returns the key/value pairs to restore. */
    fun parseBackup(text: String): Result<Map<String, String>> = runCatching {
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "Not an OpenSRO NIX profile backup." }
        require(root.optInt("version", 0) in 1..FORMAT_VERSION) { "Backup was made by a newer app version." }
        val keys = root.getJSONObject("keys")
        val result = LinkedHashMap<String, String>()
        for (k in keys.keys()) {
            if (!isBackedUpKey(k)) continue
            val v = keys.opt(k)
            if (v is String) result[k] = v
        }
        require(result.isNotEmpty()) { "Backup contains no NIX settings." }
        result
    }

    fun importJs(entries: Map<String, String>): String {
        val body = JSONObject(entries as Map<*, *>).toString()
        return """(function(){try{
if(!window.SROLean)return JSON.stringify({ok:false,message:"Open the game with NIX loaded first."});
var d=$body,n=0;for(var k in d){if(Object.prototype.hasOwnProperty.call(d,k)){localStorage.setItem(k,d[k]);n++;}}
return JSON.stringify({ok:true,count:n});
}catch(e){return JSON.stringify({ok:false,message:String(e)});}})()"""
    }

    data class JsResult(val ok: Boolean, val message: String, val count: Int, val data: JSONObject?)

    fun parseResult(raw: String?): JsResult {
        val json = BotTelemetry.unwrap(raw)
            ?: return JsResult(false, "No response from the game page.", 0, null)
        return runCatching {
            val o = JSONObject(json)
            JsResult(o.optBoolean("ok"), o.optString("message"), o.optInt("count"), o.optJSONObject("data"))
        }.getOrElse { JsResult(false, "Unreadable response from the game page.", 0, null) }
    }
}
