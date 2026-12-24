package com.opensro.mobile

import com.opensro.mobile.input.GoldFarmBridge
import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.AppSettings
import com.opensro.mobile.model.migrateServerUrl
import com.opensro.mobile.model.BotScriptMode
import com.opensro.mobile.model.FarmSpotInfo
import com.opensro.mobile.model.ServerPreset
import com.opensro.mobile.model.UrlSanitizer
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenSroSharedTest {
    @Test
    fun migrateOnlyLegacyServerRootsOnce() {
        for (root in listOf("https://sroem.ro", "https://sroem.ddns.net", "http://sroem.ddns.net:5180", "https://sroem.ddns.net/play")) {
            for (url in listOf(root, "$root/")) {
                assertEquals("https://play.sroem.ro", migrateServerUrl(url, false))
                assertEquals(url, migrateServerUrl(url, true))
            }
        }
        for (url in listOf("https://play.sroem.ro", "https://sroem.ro/custom", "https://sroem.ddns.net/play/other", "https://sroem.ddns.net/other",
            "http://sroem.ddns.net:5180/custom", "https://example.org/")) {
            assertEquals(url, migrateServerUrl(url, false))
        }
    }

    @Test
    fun sanitizeNormalizesValidUrlsAndRejectsUnsafeSchemes() {
        assertEquals("https://opensro.online/play", UrlSanitizer.sanitize("opensro.online/play"))
        assertEquals("http://192.168.1.5:5173", UrlSanitizer.sanitize("192.168.1.5:5173"))
        assertEquals("http://localhost:8787/play", UrlSanitizer.sanitize("localhost:8787/play"))
        assertEquals("https://opensro.online/login", UrlSanitizer.sanitize("  https://opensro.online/login  "))

        assertNull(UrlSanitizer.sanitize(""))
        assertNull(UrlSanitizer.sanitize("   "))
        assertNull(UrlSanitizer.sanitize("javascript:alert(1)"))
        assertNull(UrlSanitizer.sanitize("file:///etc/passwd"))
        assertNull(UrlSanitizer.sanitize("data:text/html,<h1>x</h1>"))
        assertNull(UrlSanitizer.sanitize("https://opensro.online/play bad"))
    }

    @Test
    fun isInAppHostAllowsOpenSroAndConfiguredHostOnly() {
        assertTrue(
            UrlSanitizer.isInAppHost(
                "https://opensro.online/login",
                UrlSanitizer.DEFAULT_PLAY_URL,
            ),
        )
        assertTrue(
            UrlSanitizer.isInAppHost(
                "https://play.opensro.online/",
                UrlSanitizer.DEFAULT_PLAY_URL,
            ),
        )
        assertTrue(
            UrlSanitizer.isInAppHost(
                "http://192.168.1.5:5173/play",
                "http://192.168.1.5:5173",
            ),
        )

        assertFalse(
            UrlSanitizer.isInAppHost(
                "https://github.com/opensro-dev/opensro",
                UrlSanitizer.DEFAULT_PLAY_URL,
            ),
        )
        assertFalse(
            UrlSanitizer.isInAppHost(
                "https://discord.gg/RUua9HY657",
                UrlSanitizer.DEFAULT_PLAY_URL,
            ),
        )
        assertFalse(
            UrlSanitizer.isInAppHost(
                "intent://scan/#Intent;end",
                UrlSanitizer.DEFAULT_PLAY_URL,
            ),
        )
    }

    @Test
    fun sroKeysMatchOpenSroInputOptions() {
        assertTrue(SroKeys.ALL_KEYS.all { it.domCode.isNotEmpty() && it.domKey.isNotEmpty() })

        assertEquals(71, SroKeys.PICKUP.vkCode)
        assertEquals(73, SroKeys.INVENTORY.vkCode)
        assertEquals(83, SroKeys.SKILLS.vkCode)
        assertEquals(67, SroKeys.CHARACTER.vkCode)
        assertEquals(65, SroKeys.ACTIONS.vkCode)
        assertEquals(77, SroKeys.WORLD_MAP.vkCode)
        assertEquals(81, SroKeys.QUESTS.vkCode)
        assertEquals(80, SroKeys.PARTY.vkCode)
        assertEquals(78, SroKeys.SIT.vkCode)
        assertEquals(84, SroKeys.MACRO.vkCode)
        assertEquals("KeyT", SroKeys.MACRO.domCode)
        assertEquals(90, SroKeys.DROP_NAMES.vkCode)
        assertEquals(86, SroKeys.HIDE_PLAYERS.vkCode)
        assertEquals(9, SroKeys.BERSERK.vkCode)
        assertEquals(13, SroKeys.CHAT.vkCode)
        assertEquals(27, SroKeys.ESCAPE.vkCode)
        assertEquals(117, SroKeys.BOT_MINIMIZE.vkCode)
        assertEquals(118, SroKeys.BOT_FOLD.vkCode)
        assertEquals(119, SroKeys.BOT_TOGGLE.vkCode)

        assertEquals(listOf(112, 113, 114, 115), SroKeys.HOTBAR_PAGES.map { it.vkCode })
        assertEquals(
            listOf(49, 50, 51, 52, 53, 54, 55, 56, 57, 48),
            SroKeys.HOTBAR_SLOTS.map { it.vkCode },
        )
    }

    @Test
    fun inputBridgeGeneratesValidKeyboardAndWheelScripts() {
        val downScript = SroInputBridge.keyEventJs(SroKeys.PICKUP, down = true)
        assertTrue(downScript.contains("new KeyboardEvent(\"keydown\""))
        assertTrue(downScript.contains("code: \"KeyG\""))
        assertTrue(downScript.contains("key: \"g\""))
        assertTrue(downScript.contains("keyCode: 71"))
        assertTrue(downScript.contains("bubbles: true"))

        val tapScript = SroInputBridge.tapKeyJs(SroKeys.BERSERK)
        assertTrue(tapScript.contains("new KeyboardEvent(\"keydown\""))
        assertTrue(tapScript.contains("new KeyboardEvent(\"keyup\""))
        assertTrue(tapScript.contains("code: \"Tab\""))

        val zoomInScript = SroInputBridge.zoomWheelJs(-200)
        assertTrue(zoomInScript.contains("new WheelEvent(\"wheel\""))
        assertTrue(zoomInScript.contains("deltaY: -200"))
    }

    @Test
    fun parseDiagnosticsJsonHandlesQuotedAndMalformedPayloads() {
        val quoted = "\"{\\\"gpu\\\":true,\\\"webTransport\\\":false,\\\"canvas\\\":true,\\\"botVersion\\\":\\\"1.2.304\\\",\\\"ua\\\":\\\"Chrome/132\\\"}\""
        val parsedQuoted = SroInputBridge.parseDiagnosticsJson(quoted, "Android WebView 132")
        assertEquals("Android WebView 132", parsedQuoted.engineInfo)
        assertEquals("Available", parsedQuoted.webGpuStatus)
        assertEquals("Fallback (WebSocket)", parsedQuoted.webTransportStatus)
        assertTrue(parsedQuoted.canvasDetected)
        assertEquals("Active (v1.2.304)", parsedQuoted.botStatus)
        assertEquals("Chrome/132", parsedQuoted.userAgentSummary)

        val raw = """{"gpu":false,"webTransport":true,"canvas":false,"ua":"Safari"}"""
        val parsedRaw = SroInputBridge.parseDiagnosticsJson(raw, "iOS WKWebView")
        assertEquals("Unavailable", parsedRaw.webGpuStatus)
        assertEquals("Available", parsedRaw.webTransportStatus)
        assertFalse(parsedRaw.canvasDetected)
        assertEquals("Not attached", parsedRaw.botStatus)

        val nullResult = SroInputBridge.parseDiagnosticsJson(null, "Engine")
        assertEquals("Probe unavailable", nullResult.webGpuStatus)

        val malformed = SroInputBridge.parseDiagnosticsJson("not-json", "Engine")
        assertEquals("Probe unavailable", malformed.webGpuStatus)
    }

    @Test
    fun inlineInjectionAndUserscriptVersionParsingWorkCleanly() {
        val loaderJs = SroInputBridge.inlineBotInjectionJs("console.log('nix');")
        assertTrue(loaderJs.contains("window.top!==window"))
        assertTrue(loaderJs.contains("startsWith(\"/play\")"))
        assertTrue(loaderJs.contains("__OPENSRO_MOBILE_BOT_LOADED__"))
        assertTrue(loaderJs.contains("(0,eval)("))

        val nixHeader = """
            // ==UserScript==
            // @name         nixxane bot
            // @version      1.2.304
            // @match        https://opensro.online/play*
            // ==/UserScript==
        """.trimIndent()
        assertEquals("1.2.304", SroInputBridge.parseUserscriptVersion(nixHeader))
        assertNull(SroInputBridge.parseUserscriptVersion("// no version metadata here"))
    }

    @Test
    fun appSettingsResolvesActiveUrlDefaultsAndClampsOpacity() {
        val defaults = AppSettings()
        assertEquals(ServerPreset.CUSTOM, defaults.serverPreset)
        assertEquals("https://play.sroem.ro", defaults.activeUrl())
        assertTrue(defaults.keepAliveInBackground)
        assertEquals(BotScriptMode.NIX, defaults.botScriptMode)

        assertEquals(
            UrlSanitizer.DEFAULT_PLAY_URL,
            AppSettings(serverPreset = ServerPreset.PLAY).activeUrl(),
        )
        assertEquals(
            UrlSanitizer.DEFAULT_LOGIN_URL,
            AppSettings(serverPreset = ServerPreset.PORTAL).activeUrl(),
        )
        assertEquals(
            "http://192.168.1.10:5173/play",
            AppSettings(
                serverPreset = ServerPreset.CUSTOM,
                customUrl = "192.168.1.10:5173/play",
            ).activeUrl(),
        )
        assertEquals(
            UrlSanitizer.DEFAULT_PLAY_URL,
            AppSettings(
                serverPreset = ServerPreset.CUSTOM,
                customUrl = "javascript:bad()",
            ).activeUrl(),
        )
        assertEquals(0.30f, AppSettings(overlayOpacity = 0.05f).clampedOpacity())
        assertEquals(1.0f, AppSettings(overlayOpacity = 2.0f).clampedOpacity())
    }

    @Test
    fun sanitizeNavdataFilenameAllowsSafeFilesAndRejectsTraversal() {
        assertEquals(
            "nav01.bin",
            SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/nav01.bin?v=3d2e"),
        )
        assertEquals(
            "index.json",
            SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/index.json"),
        )
        assertNull(SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/../secret.txt"))
        assertNull(SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/sub/nav01.bin"))
        assertNull(SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/"))
        assertNull(SroInputBridge.sanitizeNavdataFilename("/other/path/nav01.bin"))
        assertNull(SroInputBridge.sanitizeNavdataFilename("/__opensro_mobile__/navdata-lean/bad name.bin"))
    }

    @Test
    fun goldFarmBridgeGeneratesScriptsAndParsesPayloads() {
        val spot = FarmSpotInfo(
            regionId = 26215,
            x = 815,
            y = 184,
            z = 479,
            level = 29,
            minLevel = 27,
            maxLevel = 30,
            spawns = 13,
            townKey = "WC",
            townName = "Donwhang",
            distM = 410,
        )
        val startJs = GoldFarmBridge.startGoldFarmJs(
            spot = spot,
            mobName = "Ong \"Elite\"",
            sellGear = true,
            limitLevelBand = true,
        )
        assertTrue(startJs.contains("window.SROLean.goldFarm.startGoldFarm"))
        assertTrue(startJs.contains("regionId:26215"))
        assertTrue(startJs.contains("mobName:\"Ong \\\"Elite\\\"\""))

        val quotedStatus =
            "\"{\\\"inWorld\\\":true,\\\"charName\\\":\\\"Hero\\\",\\\"level\\\":64,\\\"gold\\\":\\\"150000\\\",\\\"sessionGold\\\":\\\"24500\\\",\\\"freeBag\\\":18,\\\"running\\\":true,\\\"walking\\\":false,\\\"inTownTrip\\\":false,\\\"mode\\\":\\\"hunt\\\",\\\"targetName\\\":\\\"Ong (72%)\\\",\\\"currentTown\\\":\\\"\\\",\\\"homeTown\\\":\\\"Donwhang\\\",\\\"huntInclude\\\":\\\"Ong\\\",\\\"huntExclude\\\":\\\"\\\",\\\"levelMin\\\":25,\\\"levelMax\\\":33,\\\"hasSpot\\\":true,\\\"spotSummary\\\":\\\"Donwhang · 120m away\\\",\\\"stateText\\\":\\\"Hunting · Ong (72%)\\\"}\""
        val status = GoldFarmBridge.parseStatus(quotedStatus)
        assertEquals("Hero", status?.charName)
        assertEquals(64, status?.level)
        assertEquals(18, status?.freeBag)
        assertTrue(status?.running == true)
        assertEquals("Ong", status.huntInclude)

        val rawMobs = """[{"name":"Ong","level":30,"count":6,"minDistM":18,"regionId":26215,"x":800,"y":180,"z":470,"included":true,"excluded":false}]"""
        val mobs = GoldFarmBridge.parseNearbyMobs(rawMobs)
        assertEquals(1, mobs.size)
        assertEquals("Ong", mobs.first().name)
        assertEquals(6, mobs.first().count)
        assertTrue(mobs.first().included)

        val rawSpots = """[{"regionId":26215,"x":815,"y":184,"z":479,"level":29,"minLevel":27,"maxLevel":30,"spawns":13,"townKey":"WC","townName":"Donwhang","distM":410}]"""
        val spots = GoldFarmBridge.parseFarmSpots(rawSpots)
        assertEquals(1, spots.size)
        assertEquals(29, spots.first().level)
        assertEquals("Donwhang", spots.first().townName)

        val feedback = GoldFarmBridge.parseActionFeedback("""{"ok":true,"message":"Walking to spot."}""")
        assertTrue(feedback.ok)
        assertEquals("Walking to spot.", feedback.message)
    }
}
