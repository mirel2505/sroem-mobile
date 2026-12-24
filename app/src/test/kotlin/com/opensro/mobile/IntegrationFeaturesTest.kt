package com.opensro.mobile

import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.GamepadButton
import com.opensro.mobile.model.GamepadDefaults
import com.opensro.mobile.session.BotTelemetry
import com.opensro.mobile.session.NixProfileBackup
import com.opensro.mobile.ui.Format
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntegrationFeaturesTest {
    @Test
    fun jsStringLiteralRoundTripsTrickyContent() {
        val tricky = "a\"b\\c\nd\r\te</script>\u2028\u2029 \u0001 ünï 🙂 `\${x}`"
        val literal = SroInputBridge.jsStringLiteral(tricky)
        assertFalse(literal.contains("</script>"))
        assertFalse(literal.contains('\u2028') || literal.contains('\u2029'))
        // The encoding is also valid JSON, so a JSON parser must give back the original.
        assertEquals(tricky, JSONTokener(literal).nextValue())
    }

    @Test
    fun bundledScriptEmbedsLosslessly() {
        val asset = java.io.File("src/main/assets/userscripts/nix.user.js")
        assertTrue(asset.isFile, "bundled script not found from ${java.io.File(".").absolutePath}")
        val source = asset.readText()
        val injection = SroInputBridge.inlineBotInjectionJs(source)
        val start = injection.indexOf("(0,eval)(") + "(0,eval)(".length
        val end = injection.lastIndexOf(");}catch(e)")
        val decoded = JSONTokener(injection.substring(start, end)).nextValue() as String
        assertTrue(decoded.startsWith(source))
        assertTrue(source.contains("mobile: { toggle:"), "fork must expose the mobile API")
        assertTrue(source.contains("lastToast: () => UI.lastToast"), "fork must expose NIX toasts to the app")
        assertTrue(source.contains("this.lastToast = { seq:"), "UI.toast must record the last toast")
        assertTrue(source.contains("restoreGear: () =>") && source.contains("acceptGear: () =>"), "fork must expose gear review actions")
        assertTrue(source.contains("const MOBILE_CSS = ") && source.contains("this.mobile = W.__OPENSRO_MOBILE_BOT_LOADED__ === true"), "fork must ship the mobile UI mode")
    }

    @Test
    fun telemetryParsesDoublyEncodedProbeResult() {
        val inner = JSONObject(
            mapOf(
                "loaded" to true,
                "version" to "1.2.304",
                "status" to mapOf(
                    "inWorld" to true, "charName" to "Nix", "level" to 54, "gold" to "123456789012",
                    "running" to false, "stateText" to "Hunting · Wolf (40%)", "freeBag" to 12,
                ),
                "session" to mapOf("ms" to 1_800_000, "xp" to "900000", "gold" to "2500000", "kills" to 300, "deaths" to 1, "items" to 7, "sox" to 1),
                "hp" to 87.6, "mp" to 40, "running" to true,
            ),
        ).toString()
        val raw = JSONObject.quote(inner) // evaluateJavascript wraps the returned string in JSON
        val t = assertNotNull(BotTelemetry.parse(raw))
        assertTrue(t.botLoaded && t.inWorld && t.running)
        assertEquals("Nix", t.charName)
        assertEquals(54, t.level)
        assertEquals(BigInteger("123456789012"), t.gold)
        assertEquals(87, t.hpPct)
        assertEquals(300, t.kills)
        assertEquals(BigInteger.valueOf(5_000_000), t.perHour(t.sessionGold)) // 2.5M in 30 min
        assertEquals(600, t.killsPerHour())
    }

    @Test
    fun telemetryCarriesLatestNixToast() {
        val inner = """{"loaded":true,"status":{"inWorld":true},"session":{},"toast":{"seq":3,"message":"Standing in town — pick a hunting spot in Farm or Map first.","level":"warn"}}"""
        val t = assertNotNull(BotTelemetry.parse(JSONObject.quote(inner)))
        assertEquals(3, t.toastSeq)
        assertEquals("warn", t.toastLevel)
        assertTrue(t.toastMessage.contains("hunting spot"))
        val gear = assertNotNull(BotTelemetry.parse(JSONObject.quote("""{"loaded":true,"status":{},"session":{},"gearReview":true,"gearMessage":"Manual equipment move interrupted buff swaps. Check gear or use Restore combat gear."}""")))
        assertTrue(gear.gearReview)
        assertTrue(gear.gearMessage.startsWith("Manual equipment move"))
        val none = assertNotNull(BotTelemetry.parse(JSONObject.quote("""{"loaded":true,"status":{},"session":{},"toast":null}""")))
        assertFalse(none.gearReview)
        assertEquals(0, none.toastSeq)
        assertEquals("", none.toastMessage)
    }

    @Test
    fun telemetryHandlesMissingBotAndGarbage() {
        val notLoaded = BotTelemetry.parse(JSONObject.quote("""{"loaded":false}"""))
        assertNotNull(notLoaded)
        assertFalse(notLoaded.botLoaded)
        assertNull(BotTelemetry.parse(null))
        assertNull(BotTelemetry.parse("null"))
        assertNull(BotTelemetry.parse("\"not json\""))
        // Rates need at least a minute of data.
        assertNull(BotTelemetry(sessionMs = 30_000, kills = 5).killsPerHour())
    }

    @Test
    fun profileBackupNeverIncludesSavedLogin() {
        assertTrue(NixProfileBackup.isBackedUpKey("sroBotLean:v1:hunt"))
        assertTrue(NixProfileBackup.isBackedUpKey("sroAsistan:v7:profile:default"))
        assertTrue(NixProfileBackup.isBackedUpKey("sroLean:ui"))
        assertFalse(NixProfileBackup.isBackedUpKey("sroLean:login"))
        assertFalse(NixProfileBackup.isBackedUpKey("sro-lean-reload"))
        assertFalse(NixProfileBackup.isBackedUpKey("unrelated"))

        val file = JSONObject(
            mapOf(
                "format" to NixProfileBackup.FORMAT,
                "version" to 1,
                "keys" to mapOf("sroBotLean:v1:hunt" to "{\"a\":1}", "sroLean:login" to "{\"password\":\"x\"}"),
            ),
        ).toString()
        val entries = NixProfileBackup.parseBackup(file).getOrThrow()
        assertEquals(setOf("sroBotLean:v1:hunt"), entries.keys)

        assertTrue(NixProfileBackup.parseBackup("""{"format":"other","version":1,"keys":{}}""").isFailure)
        assertTrue(NixProfileBackup.parseBackup("garbage").isFailure)
    }

    @Test
    fun gamepadBindingsRoundTripAndFallBackToDefaults() {
        val custom = GamepadDefaults.BINDINGS + (GamepadButton.A to "KeyI") + (GamepadButton.B to "")
        val decoded = GamepadDefaults.decode(GamepadDefaults.encode(custom))
        assertEquals(custom, decoded)
        assertEquals(GamepadDefaults.BINDINGS, GamepadDefaults.decode(null))
        assertEquals(GamepadDefaults.BINDINGS, GamepadDefaults.decode("BOGUS=KeyZ"))
        // Every default binding must point at a real key.
        GamepadDefaults.BINDINGS.values.forEach { assertNotNull(SroKeys.byId(it), "unknown key $it") }
        assertTrue(SroKeys.BOT_TOGGLE.nativeOnly)
        assertFalse(SroKeys.PICKUP.nativeOnly)
    }

    @Test
    fun touchGuardTracksAndCancelsUnfinishedTouches() {
        val g = SroInputBridge.TOUCH_GUARD_JS
        assertTrue(g.contains("addEventListener('pointerdown'") && g.contains("'pointerup'") && g.contains("'pointercancel'"))
        assertTrue(g.contains("new PointerEvent('pointercancel'"), "stale touches are cancelled, the client's own handlers clean up")
        assertTrue(g.contains("window.top!==window"), "top frame only")
        assertTrue(SroInputBridge.RELEASE_STALE_TOUCHES_JS.contains("__osmReleaseStaleTouches"))
        assertTrue(SroInputBridge.RESET_GAME_INPUT_JS.contains("new Event('blur')"))
    }

    @Test
    fun formatIsCompactAndReadable() {
        assertEquals("999", Format.compact(999))
        assertEquals("1.2K", Format.compact(1_234))
        assertEquals("15.3M", Format.compact(15_300_000))
        assertEquals("2B", Format.compact(2_000_000_000))
        assertEquals("123M", Format.compact(123_456_789))
        assertEquals("1h 2m", Format.duration(3_725_000))
        assertEquals("0m", Format.duration(5_000))
    }
}
