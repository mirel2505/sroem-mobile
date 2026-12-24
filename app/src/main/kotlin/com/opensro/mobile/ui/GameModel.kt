package com.opensro.mobile.ui

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.opensro.mobile.CrashReporter
import com.opensro.mobile.input.GoldFarmBridge
import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKey
import com.opensro.mobile.model.AppSettings
import com.opensro.mobile.session.BrainBotConfig
import com.opensro.mobile.session.BrainServer
import com.opensro.mobile.model.BotActionFeedback
import com.opensro.mobile.model.BotLiveStatus
import com.opensro.mobile.model.FarmSpotInfo
import com.opensro.mobile.model.MonsterArea
import com.opensro.mobile.model.MonsterAtlasState
import com.opensro.mobile.model.MonsterInfo
import com.opensro.mobile.model.FarmTownOption
import com.opensro.mobile.model.NearbyMobInfo
import com.opensro.mobile.model.WebDiagnostics
import com.opensro.mobile.platform.BotHotkeyAction
import com.opensro.mobile.platform.GameWebViewActions
import com.opensro.mobile.platform.SettingsStore
import com.opensro.mobile.platform.platformEngineSummary
import com.opensro.mobile.session.BotCommands
import com.opensro.mobile.session.BotTelemetry
import com.opensro.mobile.session.GameSession
import com.opensro.mobile.session.NixProfileBackup
import org.json.JSONObject

enum class PanelPage { BOT, FARM, CONTROLS, DISPLAY, SERVER, SYSTEM }

/**
 * All state of the game screen plus the operations that talk to the page.
 * Lives as long as the activity's composition; the WebView controller is swapped
 * in and out as WebViews are (re)created.
 */
@Stable
class GameModel(
    private val appContext: Context,
    private val settingsStore: SettingsStore,
    private val onApplyWindowSettings: (AppSettings) -> Unit,
) {
    var settings by mutableStateOf(settingsStore.load())
        private set

    var controller: GameWebViewActions? by mutableStateOf(null)

    /** Bumped to replace the WebView with a fresh instance (crash recovery, bot on/off). */
    var webGeneration by mutableIntStateOf(0)
        private set

    fun recreateWebView() {
        controller = null
        GameSession.publish(null)
        webGeneration++
    }

    // Panel
    var panelOpen by mutableStateOf(false)
    var panelPage by mutableStateOf(PanelPage.BOT)

    // Transient message shown as a snackbar.
    var message: String? by mutableStateOf(null)

    // NIX in-page window
    var nixWindowVisible by mutableStateOf(false)
        private set
    // NIX mounts its window slightly after SROLean appears, so the "hide" is re-applied for a
    // few telemetry ticks after each page load (until the user touches the switch).
    private var windowPolicyTicks = 0

    // Gold farm
    var farmStatus: BotLiveStatus? by mutableStateOf(null)
        private set
    var nearbyMobs: List<NearbyMobInfo> by mutableStateOf(emptyList())
        private set
    var farmSpots: List<FarmSpotInfo> by mutableStateOf(emptyList())
        private set
    var farmTargetLevel by mutableIntStateOf(20)
        private set
    private var farmLevelInitialized = false
    var farmTown by mutableStateOf(FarmTownOption.ANY)
        private set
    var farmMobDraft by mutableStateOf("")
    var farmSellGear by mutableStateOf(true)
    var farmLimitBand by mutableStateOf(true)
    var farmFeedback: BotActionFeedback? by mutableStateOf(null)
        private set

    // Monster hunt (the server's spawn atlas)
    var monsterAtlas by mutableStateOf(MonsterAtlasState())
        private set
    var monsterQuery by mutableStateOf("")
        private set
    var monsters: List<MonsterInfo> by mutableStateOf(emptyList())
        private set
    var selectedMonster: MonsterInfo? by mutableStateOf(null)
        private set
    var monsterAreas: List<MonsterArea> by mutableStateOf(emptyList())
        private set
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var atlasPolls = 0

    // System
    var diagnostics by mutableStateOf(WebDiagnostics(engineInfo = platformEngineSummary()))
        private set
    var crashLog: String? by mutableStateOf(CrashReporter.readLastCrash(appContext))
        private set

    // Server
    var customUrlDraft by mutableStateOf(settings.customUrl)
    var customUrlError: String? by mutableStateOf(null)

    val telemetry: BotTelemetry? get() = GameSession.telemetry

    // LLM commander: the local control API the external brain calls.
    val brainServer = BrainServer { script, onResult ->
        val c = controller
        if (c == null) onResult(null) else c.evaluateJs(script, onResult)
    }
    var brainConfig: BrainBotConfig by mutableStateOf(BrainBotConfig())
        private set

    init {
        GameSession.liveNotification = settings.liveNotification
        applyBrainServer()
    }

    /** Starts or stops the control API to match the settings; a first start makes the token. */
    fun applyBrainServer() {
        val s = settings
        if (!s.llmCommander) { brainServer.stop(); return }
        if (s.llmToken.isBlank()) {
            val withToken = s.copy(llmToken = BrainServer.newToken())
            settings = withToken
            settingsStore.save(withToken)
        }
        brainServer.start(settings.llmPort, settings.llmToken, settings.llmRemote)
    }

    // Game drawing (the bot's RenderControl): paused shows a black screen, the world keeps running.
    var renderingPaused by mutableStateOf(false)
        private set

    fun refreshRendering() {
        controller?.evaluateJs("(function(){try{return !!(window.SROLean&&window.SROLean.render&&window.SROLean.render.suspended);}catch(e){return false;}})()") { raw ->
            renderingPaused = raw?.trim() == "true"
        }
    }

    fun pauseRendering(paused: Boolean) {
        controller?.evaluateJs("(function(){try{var r=window.SROLean&&window.SROLean.render;if(!r)return false;r.set(${!paused});return !!r.suspended;}catch(e){return false;}})()") { raw ->
            renderingPaused = raw?.trim() == "true"
            if (renderingPaused != paused) notify("The game page did not accept that yet.")
        }
    }

    fun newBrainToken() = updateSettings(settings.copy(llmToken = BrainServer.newToken()))

    /** The bot-side switches (per character): actions allowed, hands, chat, goal. */
    fun refreshBrainConfig(patch: String = "{}") {
        controller?.evaluateJs("(function(){try{return window.SROLean&&window.SROLean.brain?window.SROLean.brain.config(JSON.parse(${org.json.JSONObject.quote(patch)})):null;}catch(e){return null;}})()") { raw ->
            brainConfig = BrainBotConfig.parse(raw) ?: brainConfig.copy(available = false)
        }
    }

    fun setBrainSwitch(key: String, value: Boolean) = refreshBrainConfig(org.json.JSONObject().put(key, value).toString())

    fun setBrainGoal(goal: String) = refreshBrainConfig(org.json.JSONObject().put("goal", goal).toString())

    fun updateSettings(candidate: AppSettings) {
        val normalized = candidate.copy(
            overlayOpacity = candidate.clampedOpacity(),
            controlScale = candidate.clampedScale(),
        )
        val previous = settings
        settings = normalized
        settingsStore.save(normalized)
        GameSession.liveNotification = normalized.liveNotification
        onApplyWindowSettings(normalized)
        if (previous.nativeBotPanel != normalized.nativeBotPanel) setNixWindow(!normalized.nativeBotPanel)
        // The bot is injected when a WebView is created, so switching it needs a new WebView.
        if (previous.botScriptMode != normalized.botScriptMode) recreateWebView()
        if (previous.llmCommander != normalized.llmCommander || previous.llmRemote != normalized.llmRemote ||
            previous.llmPort != normalized.llmPort || previous.llmToken != normalized.llmToken) applyBrainServer()
    }

    fun notify(text: String) {
        message = text
    }

    // ---- page lifecycle ----

    // Last NIX toast already shown (-1: baseline not taken yet for this page, so old toasts aren't replayed).
    private var lastToastSeq = -1

    fun onPageStarted() {
        lastToastSeq = -1
        windowPolicyTicks = 0
        nixWindowVisible = false
    }

    fun onTelemetry(t: BotTelemetry?) {
        GameSession.publish(t)
        surfaceNixToast(t)
        if (t?.botLoaded == true && windowPolicyTicks < WINDOW_POLICY_TICKS) {
            windowPolicyTicks++
            if (settings.nativeBotPanel) applyNixWindow(false) else refreshNixWindowState()
        }
    }

    /** NIX explains itself only inside its own window; show its messages natively while that window is hidden. */
    private fun surfaceNixToast(t: BotTelemetry?) {
        if (t == null || !t.botLoaded) return
        if (lastToastSeq < 0 || t.toastSeq < lastToastSeq) {
            lastToastSeq = t.toastSeq // first sample on this page, or NIX restarted
            return
        }
        if (t.toastSeq > lastToastSeq) {
            lastToastSeq = t.toastSeq
            if (!nixWindowVisible && t.toastMessage.isNotBlank()) notify(t.toastMessage)
        }
    }

    fun pollTelemetry() {
        val c = controller ?: return
        c.evaluateJs(BotTelemetry.PROBE_JS) { raw -> onTelemetry(BotTelemetry.parse(raw)) }
    }

    // ---- bot control ----

    fun toggleBot(haptics: Haptics? = null) {
        val c = controller ?: return notify("The game is still loading.")
        c.evaluateJs(BotCommands.TOGGLE) { raw ->
            val r = parseCommand(raw)
            if (!r.ok) {
                haptics?.reject()
                notify(r.message)
            } else {
                haptics?.confirm()
            }
            pollTelemetry()
        }
    }

    fun stopBot() {
        val c = controller ?: return
        c.evaluateJs(BotCommands.STOP) { raw ->
            val r = parseCommand(raw)
            if (!r.ok) notify(r.message)
            pollTelemetry()
        }
    }

    fun goToTown() {
        val c = controller ?: return
        c.evaluateJs(GoldFarmBridge.goToTownJs()) { raw ->
            val fb = GoldFarmBridge.parseActionFeedback(raw)
            farmFeedback = fb
            notify(fb.message.ifBlank { if (fb.ok) "Heading to town." else "Couldn't start a town trip." })
            pollTelemetry()
        }
    }

    /** User-initiated: stops the automatic hide for this page. */
    /** Puts the combat weapon/shield back after an interrupted buff swap (NIX explains via toast if it can't). */
    fun restoreCombatGear() {
        controller?.evaluateJs(BotCommands.RESTORE_GEAR) { pollTelemetry() }
    }

    /** Accepts what is worn now as the combat gear. */
    fun acceptCurrentGear() {
        controller?.evaluateJs(BotCommands.ACCEPT_GEAR) { pollTelemetry() }
    }

    fun openAutoHunt() {
        val c = controller ?: return notify("The game is still loading.")
        windowPolicyTicks = WINDOW_POLICY_TICKS
        c.evaluateJs(BotCommands.OPEN_AUTO) { raw ->
            val result = parseCommand(raw)
            if (result.ok && result.visible == true) {
                nixWindowVisible = true
                panelOpen = false
            } else {
                notify(result.message.ifBlank { "Could not open Auto hunt." })
            }
        }
    }

    fun setNixWindow(visible: Boolean) {
        windowPolicyTicks = WINDOW_POLICY_TICKS
        applyNixWindow(visible)
    }

    private fun applyNixWindow(visible: Boolean) {
        val c = controller ?: return
        c.evaluateJs(BotCommands.setWindow(visible)) { raw ->
            val r = parseCommand(raw)
            if (r.ok) nixWindowVisible = r.visible ?: visible
        }
    }

    private fun refreshNixWindowState() {
        controller?.evaluateJs(BotCommands.WINDOW_VISIBLE) { raw ->
            parseCommand(raw).visible?.let { nixWindowVisible = it }
        }
    }

    fun resetGameInput() {
        val c = controller ?: return
        c.evaluateJs(SroInputBridge.RESET_GAME_INPUT_JS) { notify("Touch input reset. Try the camera now.") }
    }

    fun sendKey(key: SroKey) {
        controller?.sendKeyTap(key)
    }

    fun sendHotkey(action: BotHotkeyAction) {
        controller?.sendBotHotkey(action)
    }

    // ---- gold farm ----

    private var farmPending by mutableIntStateOf(0)
    val farmRefreshing: Boolean get() = farmPending > 0

    /** [includeSpots]: the spot search is comparatively heavy for NIX, so it only runs on demand. */
    fun refreshFarm(includeSpots: Boolean = true) {
        val c = controller ?: return
        farmPending += 2
        c.evaluateJs(GoldFarmBridge.statusJs()) { raw ->
            val parsed = GoldFarmBridge.parseStatus(raw)
            farmStatus = parsed
            if (!farmLevelInitialized && parsed != null && parsed.level > 0) {
                farmLevelInitialized = true
                farmTargetLevel = (parsed.level - 15).coerceIn(1, 88)
                refreshSpots()
            } else if (includeSpots) {
                refreshSpots()
            }
            farmPending = (farmPending - 1).coerceAtLeast(0)
        }
        c.evaluateJs(GoldFarmBridge.nearbyMobsJs()) { raw ->
            nearbyMobs = GoldFarmBridge.parseNearbyMobs(raw)
            farmPending = (farmPending - 1).coerceAtLeast(0)
        }
    }

    private fun refreshSpots() {
        controller?.evaluateJs(GoldFarmBridge.findSpotsJs(farmTargetLevel, farmTown.townKey, 12)) { raw ->
            farmSpots = GoldFarmBridge.parseFarmSpots(raw)
        }
    }

    fun setTargetLevel(level: Int) {
        farmTargetLevel = level
        refreshSpots()
    }

    fun setTown(town: FarmTownOption) {
        farmTown = town
        refreshSpots()
    }

    private fun farmAction(js: String) {
        controller?.evaluateJs(js) { raw ->
            farmFeedback = GoldFarmBridge.parseActionFeedback(raw)
            refreshFarm(includeSpots = false)
            pollTelemetry()
        }
    }

    private fun farmFilterAction(js: String) {
        controller?.evaluateJs(js) { raw ->
            GoldFarmBridge.parseStatus(raw)?.let { farmStatus = it }
            refreshFarm(includeSpots = false)
        }
    }

    fun walkAndFarm(spot: FarmSpotInfo) =
        farmAction(GoldFarmBridge.startGoldFarmJs(spot, farmMobDraft, farmSellGear, farmLimitBand))

    fun farmHere(mobName: String) = farmAction(GoldFarmBridge.farmHereForMobJs(mobName, farmSellGear))

    fun toggleInclude(mobName: String) = farmFilterAction(GoldFarmBridge.toggleMobIncludeJs(mobName))

    fun toggleExclude(mobName: String) = farmFilterAction(GoldFarmBridge.toggleMobExcludeJs(mobName))

    fun clearMobFilter() {
        farmMobDraft = ""
        farmFilterAction(GoldFarmBridge.clearMobFilterJs())
    }

    // ---- monster hunt ----

    /** Loads the atlas status, polling while the page fetches it, then the monster list. */
    fun refreshMonsters() {
        val c = controller ?: return
        c.evaluateJs(GoldFarmBridge.monsterAtlasJs()) { raw ->
            monsterAtlas = GoldFarmBridge.parseMonsterAtlas(raw)
            when {
                monsterAtlas.ready -> { atlasPolls = 0; loadMonsterList() }
                atlasPolls++ < 20 -> mainHandler.postDelayed({ refreshMonsters() }, 1000)
            }
        }
    }

    private fun loadMonsterList() {
        controller?.evaluateJs(GoldFarmBridge.monstersJs(monsterQuery)) { raw ->
            monsters = GoldFarmBridge.parseMonsters(raw)
        }
    }

    fun setMonsterSearch(query: String) {
        monsterQuery = query
        if (monsterAtlas.ready) loadMonsterList()
    }

    fun selectMonster(monster: MonsterInfo) {
        selectedMonster = monster
        monsterAreas = emptyList()
        controller?.evaluateJs(GoldFarmBridge.monsterAreasJs(monster.id)) { raw ->
            if (selectedMonster?.id == monster.id) monsterAreas = GoldFarmBridge.parseMonsterAreas(raw)
        }
    }

    fun clearMonster() {
        selectedMonster = null
        monsterAreas = emptyList()
    }

    fun huntMonster(area: MonsterArea) {
        val monster = selectedMonster ?: return
        farmAction(GoldFarmBridge.huntMonsterJs(monster.id, area.index, farmSellGear))
        mainHandler.postDelayed({ refreshMonsters() }, 600)
    }

    // ---- profile backup ----

    fun exportProfile(onReady: (fileName: String, json: String) -> Unit) {
        val c = controller ?: return notify("The game is still loading.")
        c.evaluateJs(NixProfileBackup.exportJs()) { raw ->
            val r = NixProfileBackup.parseResult(raw)
            val data = r.data
            if (!r.ok || data == null) {
                notify(r.message.ifBlank { "Couldn't read NIX settings." })
            } else {
                val name = telemetry?.charName?.takeIf { it.isNotBlank() } ?: "profile"
                val safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_")
                onReady("nix-$safe-${System.currentTimeMillis() / 1000}.json", data.toString(2))
            }
        }
    }

    fun importProfile(text: String) {
        val entries = NixProfileBackup.parseBackup(text).getOrElse {
            return notify(it.message ?: "Invalid backup file.")
        }
        val c = controller ?: return notify("The game is still loading.")
        c.evaluateJs(NixProfileBackup.importJs(entries)) { raw ->
            val r = NixProfileBackup.parseResult(raw)
            if (r.ok) {
                notify("Restored ${r.count} NIX settings. Reloading…")
                c.reload()
            } else {
                notify(r.message.ifBlank { "Restore failed." })
            }
        }
    }

    // ---- system ----

    fun runDiagnostics() {
        val c = controller ?: return
        c.evaluateJs(SroInputBridge.diagnosticsProbeJs()) { raw ->
            diagnostics = SroInputBridge.parseDiagnosticsJson(raw, platformEngineSummary())
        }
    }

    fun clearCrashLog() {
        CrashReporter.clearLastCrash(appContext)
        crashLog = null
    }

    // ---- helpers ----

    private companion object {
        const val WINDOW_POLICY_TICKS = 5
    }

    private data class CommandResult(val ok: Boolean, val message: String, val visible: Boolean?)

    private fun parseCommand(raw: String?): CommandResult {
        val json = BotTelemetry.unwrap(raw) ?: return CommandResult(false, "No response from the game page.", null)
        return runCatching {
            val o = JSONObject(json)
            CommandResult(
                ok = o.optBoolean("ok"),
                message = o.optString("message"),
                visible = if (o.has("visible")) o.optBoolean("visible") else null,
            )
        }.getOrElse { CommandResult(false, "Unreadable response from the game page.", null) }
    }
}
