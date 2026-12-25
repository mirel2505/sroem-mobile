package com.opensro.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.BotScriptMode
import com.opensro.mobile.model.GamepadButton
import com.opensro.mobile.model.GamepadDefaults
import com.opensro.mobile.model.OrientationMode
import com.opensro.mobile.model.ServerPreset
import com.opensro.mobile.model.UrlSanitizer
import com.opensro.mobile.platform.BotHotkeyAction
import com.opensro.mobile.platform.BundledBot
import kotlinx.coroutines.delay

/** Host-provided actions that need the Activity (system intents, file pickers). */
class PanelHost(
    val onOpenBatterySettings: () -> Unit,
    val onExportProfile: () -> Unit,
    val onImportProfile: () -> Unit,
)

/** Special gamepad binding that opens/closes this panel instead of sending a key. */
const val BINDING_OPEN_PANEL = "app:panel"

private data class PageSpec(val page: PanelPage, val label: String, val icon: ImageVector)

private val PAGES = listOf(
    PageSpec(PanelPage.BOT, "Bot", Icons.Filled.Face),
    PageSpec(PanelPage.FARM, "Farm", Icons.Filled.LocationOn),
    PageSpec(PanelPage.CONTROLS, "Controls", Icons.Filled.Build),
    PageSpec(PanelPage.DISPLAY, "Display", Icons.Filled.Settings),
    PageSpec(PanelPage.SERVER, "Server", Icons.Filled.Home),
    PageSpec(PanelPage.SYSTEM, "System", Icons.Filled.Info),
)

@Composable
fun ControlPanel(model: GameModel, host: PanelHost, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    Surface(
        modifier = modifier.fillMaxHeight(),
        color = SroColors.Surface,
        shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        tonalElevation = 2.dp,
        shadowElevation = 12.dp,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            NavigationRail(
                containerColor = Color.Transparent,
                header = {
                    IconButton(onClick = { model.panelOpen = false }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close panel", tint = SroColors.TextMuted)
                    }
                },
            ) {
                Spacer(Modifier.weight(1f))
                PAGES.forEach { spec ->
                    val visible = spec.page != PanelPage.FARM || model.settings.botScriptMode == BotScriptMode.NIX
                    if (visible) {
                        NavigationRailItem(
                            selected = model.panelPage == spec.page,
                            onClick = {
                                haptics.tap()
                                model.panelPage = spec.page
                            },
                            icon = { Icon(spec.icon, contentDescription = spec.label) },
                            label = { Text(spec.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = SroColors.GoldPrimary,
                                selectedTextColor = SroColors.GoldPrimary,
                                indicatorColor = SroColors.GoldPrimary.copy(alpha = 0.16f),
                                unselectedIconColor = SroColors.TextMuted,
                                unselectedTextColor = SroColors.TextMuted,
                            ),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
            }

            AnimatedContent(
                targetState = model.panelPage,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "panel-page",
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 8.dp, end = 20.dp, top = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    when (page) {
                        PanelPage.BOT -> BotPage(model, host)
                        PanelPage.FARM -> FarmPage(model)
                        PanelPage.CONTROLS -> ControlsPage(model)
                        PanelPage.DISPLAY -> DisplayPage(model, host)
                        PanelPage.SERVER -> ServerPage(model)
                        PanelPage.SYSTEM -> SystemPage(model)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Bot

@Composable
private fun BotPage(model: GameModel, host: PanelHost) {
    val t = model.telemetry
    val haptics = rememberHaptics()

    if (model.settings.botScriptMode == BotScriptMode.OFF) {
        PageTitle("Bot is off", "Turn the NIX bot on in System to farm automatically.")
        Button(onClick = { model.updateSettings(model.settings.copy(botScriptMode = BotScriptMode.NIX)) }) {
            Text("Turn on NIX")
        }
        return
    }

    when {
        t == null || !t.botLoaded -> {
            PageTitle("Waiting for the game", "NIX starts when the game page finishes loading.")
            return
        }
        !t.inWorld -> {
            PageTitle("Not in world", "Log in and pick a character in the game. Bot controls appear here once you're in.")
            BotProfileGroup(host)
            return
        }
    }
    t!!

    // Header: who / what
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(
                when {
                    t.isDead -> SroColors.Danger
                    t.running -> SroColors.Success
                    else -> SroColors.TextMuted
                },
            )
            Spacer(Modifier.width(8.dp))
            Text(
                buildString {
                    append(t.charName.ifBlank { "Character" })
                    if (t.level > 0) append("  ·  Lv ${t.level}")
                },
                style = MaterialTheme.typography.headlineSmall,
                color = SroColors.TextPrimary,
            )
        }
        Text(
            t.stateText.ifBlank { if (t.running) "Running" else "Idle" },
            style = MaterialTheme.typography.bodyMedium,
            color = SroColors.TextMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Meter("HP", if (t.hpPct >= 0) t.hpPct / 100f else -1f, SroColors.Hp, Modifier.fillMaxWidth())
        Meter("MP", if (t.mpPct >= 0) t.mpPct / 100f else -1f, SroColors.Mp, Modifier.fillMaxWidth())
    }

    if (t.gearReview) GearReviewCard(t.gearMessage, model)

    // Primary actions
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = { model.toggleBot(haptics) },
            modifier = Modifier.weight(1f).height(52.dp),
            colors = if (t.running) {
                ButtonDefaults.buttonColors(containerColor = SroColors.SurfaceHigh, contentColor = SroColors.TextPrimary)
            } else {
                ButtonDefaults.buttonColors(containerColor = SroColors.GoldPrimary, contentColor = Color(0xFF1B1405))
            },
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(if (t.running) "Stop bot" else "Start bot", fontWeight = FontWeight.SemiBold)
        }
        FilledTonalButton(
            onClick = { haptics.tap(); model.goToTown() },
            modifier = Modifier.height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) { Text("Town") }
    }

    SettingsGroup("Automation") {
        ActionRow(
            title = "Auto hunt",
            subtitle = "Check your spot, resume on entry and retry temporary stops.",
            trailing = "›",
        ) { model.openAutoHunt() }
    }

    // Session stats
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("This session", style = MaterialTheme.typography.labelMedium, color = SroColors.GoldPrimary, modifier = Modifier.padding(start = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Gold", "+" + Format.compact(t.sessionGold), t.perHour(t.sessionGold)?.let { Format.compact(it) + " / h" })
            StatTile("Kills", t.kills.toString(), t.killsPerHour()?.let { "$it / h" })
            StatTile("XP", Format.compact(t.sessionXp), t.perHour(t.sessionXp)?.let { Format.compact(it) + " / h" })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Items", t.items.toString(), if (t.sox > 0) "${t.sox} SoX" else null)
            StatTile("Bag", "${t.freeBag} free", null)
            StatTile("Time", Format.duration(t.sessionMs), if (t.deaths > 0) "${t.deaths} deaths" else null)
        }
    }

    SettingsGroup("Hunting") {
        InfoRow("Gold", Format.compact(t.gold))
        GroupDivider()
        InfoRow("Spot", t.spotSummary.ifBlank { "No spot saved" })
        if (t.targetName.isNotBlank()) {
            GroupDivider()
            InfoRow("Target", t.targetName)
        }
        GroupDivider()
        ActionRow("Pick a spot or monsters", "Gold Farm finder and nearby monster picker", trailing = "›") {
            model.panelPage = PanelPage.FARM
        }
    }

    SettingsGroup("NIX") {
        SwitchRow(
            title = "Show NIX window",
            subtitle = "Full NIX settings on top of the game. Hide it again when you're done.",
            checked = model.nixWindowVisible,
            onCheckedChange = { model.setNixWindow(it) },
        )
        GroupDivider()
        ActionRow("Fold NIX window", "Same as F7") { model.sendHotkey(BotHotkeyAction.FOLD_F7) }
    }

    LlmCommanderGroup(model)

    BotProfileGroup(host)
}

/** The local control API for an external LLM commander (tools/brain), and the bot's own switches for it. */
@Composable
private fun LlmCommanderGroup(model: GameModel) {
    val s = model.settings
    val b = model.brainConfig
    val context = LocalContext.current
    LaunchedEffect(s.llmCommander) { if (s.llmCommander) model.refreshBrainConfig() }
    SettingsGroup("LLM commander") {
        SwitchRow(
            title = "Control API",
            subtitle = if (s.llmCommander) {
                if (model.brainServer.running) "Listening on ${if (s.llmRemote) "all networks" else "this phone"}, port ${model.brainServer.port}" else model.brainServer.lastError.ifBlank { "Starting…" }
            } else "Lets an LLM brain (Claude Code, Codex, opencode, Gemini or an API) read the game and give orders",
            checked = s.llmCommander,
            onCheckedChange = { model.updateSettings(s.copy(llmCommander = it)) },
        )
        if (s.llmCommander) {
            GroupDivider()
            SwitchRow("Allow actions", "Off: the brain can only watch", b.enabled) { model.setBrainSwitch("enabled", it) }
            GroupDivider()
            SwitchRow("Hands", "Single moves, targets, skills, items and NPC talk; pauses automation while it drives", b.hands) { model.setBrainSwitch("hands", it) }
            GroupDivider()
            SwitchRow("Chat", "Lets it whisper and talk in general chat", b.chat) { model.setBrainSwitch("chat", it) }
            GroupDivider()
            var goal by remember(b.goal) { mutableStateOf(b.goal) }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it.take(500) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Goal for the brain") },
                    placeholder = { Text("e.g. Reach level 40, keep 2M gold") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SroColors.GoldPrimary,
                        unfocusedBorderColor = SroColors.GoldDim,
                        focusedTextColor = SroColors.TextPrimary,
                        unfocusedTextColor = SroColors.TextPrimary,
                    ),
                )
                if (goal != b.goal) {
                    TextButton(onClick = { model.setBrainGoal(goal) }) { Text("Save goal", color = SroColors.GoldPrimary) }
                }
            }
            GroupDivider()
            SwitchRow("Reachable from other devices", "For a brain on a PC on the same network; keep off otherwise", s.llmRemote) {
                model.updateSettings(s.copy(llmRemote = it))
            }
            GroupDivider()
            val host = if (s.llmRemote) (com.opensro.mobile.session.BrainServer.lanAddresses().firstOrNull() ?: "this-phone-ip") else "127.0.0.1"
            val livePort = model.brainServer.port.takeIf { it > 0 } ?: s.llmPort
            val pairing = "--url http://$host:$livePort --token ${s.llmToken}"
            ActionRow("Copy pairing", "Paste into opensro-brain: $host:$livePort, token ${s.llmToken.take(4)}…", trailing = "⧉") {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("opensro-brain pairing", pairing))
                model.notify("Pairing copied.")
            }
            GroupDivider()
            ActionRow("New token", "Disconnects every paired brain", destructive = true) { model.newBrainToken() }
        }
    }
}

/** NIX won't hunt until gear is reviewed after a manual weapon/shield move interrupted a buff swap. */
@Composable
private fun GearReviewCard(message: String, model: GameModel) {
    val haptics = rememberHaptics()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = SroColors.GoldPrimary.copy(alpha = 0.12f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Check your weapon first", style = MaterialTheme.typography.titleMedium, color = SroColors.GoldPrimary)
            Text(
                message.ifBlank { "A buff weapon swap was interrupted. NIX won't hunt until your combat gear is confirmed." },
                style = MaterialTheme.typography.bodyMedium,
                color = SroColors.TextPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { haptics.confirm(); model.restoreCombatGear() },
                    colors = ButtonDefaults.buttonColors(containerColor = SroColors.GoldPrimary, contentColor = Color(0xFF1B1405)),
                ) { Text("Restore combat gear") }
                FilledTonalButton(onClick = { haptics.tap(); model.acceptCurrentGear() }) { Text("Use current gear") }
            }
        }
    }
}

@Composable
private fun BotProfileGroup(host: PanelHost) {
    SettingsGroup("NIX profile") {
        ActionRow("Back up settings", "Save hunt setup, routes and profiles to a file") { host.onExportProfile() }
        GroupDivider()
        ActionRow("Restore settings", "Load a backup file and reload the game") { host.onImportProfile() }
    }
}

// ---------------------------------------------------------------- Farm

@Composable
private fun FarmPage(model: GameModel) {
    LaunchedEffect(Unit) {
        model.refreshFarm(includeSpots = true)
        while (true) {
            delay(6_000)
            model.refreshFarm(includeSpots = false)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            PageTitle("Gold Farm", "Find a lower-level spot to farm gold safely, or pick monsters around you.")
        }
        IconButton(onClick = { model.refreshFarm() }, enabled = !model.farmRefreshing) {
            Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = SroColors.TextMuted)
        }
    }
    GoldFarmContent(
        status = model.farmStatus,
        nearbyMobs = model.nearbyMobs,
        spots = model.farmSpots,
        targetLevel = model.farmTargetLevel,
        selectedTown = model.farmTown,
        mobFilterDraft = model.farmMobDraft,
        sellGear = model.farmSellGear,
        limitLevelBand = model.farmLimitBand,
        feedback = model.farmFeedback,
        onTargetLevelChange = model::setTargetLevel,
        onTownSelected = model::setTown,
        onMobFilterDraftChange = { model.farmMobDraft = it },
        onSellGearChange = { model.farmSellGear = it },
        onLimitLevelBandChange = { model.farmLimitBand = it },
        onWalkAndFarmSpot = model::walkAndFarm,
        onToggleIncludeMob = model::toggleInclude,
        onToggleExcludeMob = model::toggleExclude,
        onFarmHereForMob = model::farmHere,
        onClearMobFilter = model::clearMobFilter,
        onRefresh = model::refreshFarm,
        monsterAtlas = model.monsterAtlas,
        monsterQuery = model.monsterQuery,
        monsters = model.monsters,
        selectedMonster = model.selectedMonster,
        monsterAreas = model.monsterAreas,
        onMonsterTabOpen = model::refreshMonsters,
        onMonsterQueryChange = model::setMonsterSearch,
        onSelectMonster = model::selectMonster,
        onClearMonster = model::clearMonster,
        onHuntMonster = model::huntMonster,
    )
}

// ---------------------------------------------------------------- Controls

@Composable
private fun ControlsPage(model: GameModel) {
    val s = model.settings
    PageTitle("Controls", "Touch buttons are off by default so nothing covers the game.")

    SettingsGroup("Touch") {
        SwitchRow("Skill bar", "Slots 1–0 and bars F1–F4 along the bottom", s.showQuickHotbar) {
            model.updateSettings(s.copy(showQuickHotbar = it))
        }
        GroupDivider()
        SwitchRow("Action buttons", "Pick up, Berserk, Sit, Inventory, Map… on the right", s.showSideShortcuts) {
            model.updateSettings(s.copy(showSideShortcuts = it))
        }
        GroupDivider()
        SliderRow("Button size", "${(s.clampedScale() * 100).toInt()}%", s.clampedScale(), 0.8f..1.5f) {
            model.updateSettings(s.copy(controlScale = it))
        }
        GroupDivider()
        SliderRow("Button opacity", "${(s.clampedOpacity() * 100).toInt()}%", s.clampedOpacity(), 0.3f..1f) {
            model.updateSettings(s.copy(overlayOpacity = it))
        }
        GroupDivider()
        SwitchRow("Back closes game windows", "Back sends Esc; press twice quickly to leave", s.backSendsEscape) {
            model.updateSettings(s.copy(backSendsEscape = it))
        }
    }

    SettingsGroup("Camera") {
        ActionRow("Fix stuck camera", "If dragging no longer turns the camera. Fixed automatically in most cases.") {
            model.resetGameInput()
        }
        GroupDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(onClick = { model.controller?.sendZoom(-200) }, modifier = Modifier.weight(1f)) { Text("Zoom in") }
            FilledTonalButton(onClick = { model.controller?.sendZoom(200) }, modifier = Modifier.weight(1f)) { Text("Zoom out") }
        }
    }

    SettingsGroup("Gamepad") {
        GamepadButton.entries.forEachIndexed { index, button ->
            if (index > 0) GroupDivider()
            GamepadBindingRow(
                button = button,
                bindingId = s.gamepadBindings[button].orEmpty(),
                onChange = { id -> model.updateSettings(s.copy(gamepadBindings = s.gamepadBindings + (button to id))) },
            )
        }
        GroupDivider()
        ActionRow("Reset to defaults") { model.updateSettings(s.copy(gamepadBindings = GamepadDefaults.BINDINGS)) }
    }
}

private fun bindingLabel(id: String): String = when (id) {
    "" -> "Not bound"
    BINDING_OPEN_PANEL -> "Open this panel"
    else -> SroKeys.byId(id)?.let { "${it.label} (${it.shortLabel})" } ?: id
}

@Composable
private fun GamepadBindingRow(button: GamepadButton, bindingId: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionRow(title = button.label, trailing = bindingLabel(bindingId)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val options = listOf("", BINDING_OPEN_PANEL) + SroKeys.ALL_KEYS.map { it.id }.distinct()
            options.forEach { id ->
                DropdownMenuItem(
                    text = { Text(bindingLabel(id), color = if (id == bindingId) SroColors.GoldPrimary else SroColors.TextPrimary) },
                    onClick = {
                        open = false
                        onChange(id)
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Display

@Composable
private fun DisplayPage(model: GameModel, host: PanelHost) {
    val s = model.settings
    PageTitle("Display & background")
    LaunchedEffect(Unit) { model.refreshRendering() }

    SettingsGroup("Performance") {
        SwitchRow(
            "Pause game drawing",
            "Black screen while the bot plays: much less heat, battery and lag. The game keeps running; switch off to see it again.",
            model.renderingPaused,
        ) { model.pauseRendering(it) }
    }

    SettingsGroup("Screen") {
        SwitchRow("Full screen", "Hide the status and navigation bars", s.immersiveMode) {
            model.updateSettings(s.copy(immersiveMode = it))
        }
        GroupDivider()
        SwitchRow("Landscape only", "Lock the game to widescreen", s.orientationMode == OrientationMode.LANDSCAPE_LOCK) {
            model.updateSettings(s.copy(orientationMode = if (it) OrientationMode.LANDSCAPE_LOCK else OrientationMode.AUTO))
        }
        GroupDivider()
        SwitchRow("Keep screen on", "Don't sleep while the game is open", s.keepScreenOn) {
            model.updateSettings(s.copy(keepScreenOn = it))
        }
        GroupDivider()
        SwitchRow("Bot status pill", "Small status at the top edge while the bot runs", s.showStatusPill) {
            model.updateSettings(s.copy(showStatusPill = it))
        }
    }

    SettingsGroup("When you leave the app") {
        SwitchRow("Keep running in background", "Game and bot stay connected when you switch apps", s.keepAliveInBackground) {
            model.updateSettings(s.copy(keepAliveInBackground = it))
        }
        GroupDivider()
        SwitchRow("Picture-in-picture", "Shrink to a floating window while the bot is running", s.pictureInPicture) {
            model.updateSettings(s.copy(pictureInPicture = it))
        }
        GroupDivider()
        SwitchRow("Live notification", "Bot status, gold/h and Start/Stop in the notification", s.liveNotification) {
            model.updateSettings(s.copy(liveNotification = it))
        }
        GroupDivider()
        ActionRow("Battery optimization", "Allow unrestricted battery use so Android doesn't stop the bot", trailing = "›") {
            host.onOpenBatterySettings()
        }
    }
}

// ---------------------------------------------------------------- Server

@Composable
private fun ServerPage(model: GameModel) {
    val s = model.settings
    PageTitle("Server", s.activeUrl())

    val presets = ServerPreset.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        presets.forEachIndexed { index, preset ->
            SegmentedButton(
                selected = s.serverPreset == preset,
                onClick = {
                    model.updateSettings(s.copy(serverPreset = preset))
                    if (preset != ServerPreset.CUSTOM) {
                        model.customUrlError = null
                        model.controller?.loadUrl(preset.url)
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(index, presets.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = SroColors.GoldPrimary.copy(alpha = 0.20f),
                    activeContentColor = SroColors.GoldPrimary,
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = SroColors.TextMuted,
                    activeBorderColor = SroColors.Outline,
                    inactiveBorderColor = SroColors.Outline,
                ),
                label = { Text(preset.displayName.removeSuffix(" OpenSRO").removePrefix("Play ").ifBlank { "Play" }) },
            )
        }
    }

    if (s.serverPreset == ServerPreset.CUSTOM) {
        val connect: () -> Unit = {
            val sanitized = UrlSanitizer.sanitize(model.customUrlDraft)
            if (sanitized == null) {
                model.customUrlError = "Enter a valid http:// or https:// address"
            } else {
                model.customUrlDraft = sanitized
                model.customUrlError = null
                model.updateSettings(s.copy(serverPreset = ServerPreset.CUSTOM, customUrl = sanitized))
                model.controller?.loadUrl(sanitized)
            }
        }
        OutlinedTextField(
            value = model.customUrlDraft,
            onValueChange = {
                model.customUrlDraft = it
                model.customUrlError = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Server address") },
            placeholder = { Text("https://… or 192.168.x.x:port") },
            singleLine = true,
            isError = model.customUrlError != null,
            supportingText = model.customUrlError?.let { err -> { Text(err) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect() }),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SroColors.GoldPrimary,
                unfocusedBorderColor = SroColors.Outline,
            ),
        )
        Button(onClick = connect) { Text("Connect") }
    }

    SettingsGroup("Page") {
        ActionRow("Reload game", "NIX resumes hunting after the reload") { model.controller?.reload(); model.panelOpen = false }
        GroupDivider()
        ActionRow("Clear web cache", "Frees space and fixes stale game files. You stay logged in.") {
            model.controller?.clearCache()
            model.notify("Cache cleared.")
        }
    }
}

// ---------------------------------------------------------------- System

@Composable
private fun SystemPage(model: GameModel) {
    val s = model.settings
    val context = LocalContext.current
    val appVersion = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    LaunchedEffect(Unit) { model.runDiagnostics() }

    PageTitle("System", "OpenSRO Mobile $appVersion")

    val activity = androidx.activity.compose.LocalActivity.current as? com.opensro.mobile.RealGameActivity
    val delivery = activity?.delivery
    if (delivery != null) {
        val downloading = delivery.downloadMode == true
        val progress = delivery.progress
        if (downloading && progress != null) {
            Text(if (progress.files > 0) "${progress.status} · ${progress.count} / ${progress.files} fișiere"
                else progress.status, color = SroColors.TextPrimary)
        }
        FilledTonalButton(
            enabled = downloading || activity?.updater?.canSync == true,
            onClick = {
                if (downloading || activity?.updater?.canSync == true) delivery.select(!downloading, s.activeUrl())
            }
        ) {
            Text(if (downloading) "Joacă direct" else "Descarcă jocul")
        }
    }

    val updates = activity?.updater
    if (updates != null) {
        FilledTonalButton(
            onClick = { if (delivery?.progress == null) updates.check() },
            enabled = !updates.busy && delivery?.progress == null
        ) {
            Text("Verifică actualizări")
        }
    }

    LlmCommanderGroup(model)

    SettingsGroup("Bot") {
        SwitchRow("NIX bot", "Bundled NIX ${BundledBot.version ?: ""} with Gold Farm. Turning this off reloads the game.", s.botScriptMode == BotScriptMode.NIX) { on ->
            model.updateSettings(s.copy(botScriptMode = if (on) BotScriptMode.NIX else BotScriptMode.OFF))
        }
        GroupDivider()
        SwitchRow("Native bot panel", "Hide NIX's own window and use this panel instead", s.nativeBotPanel) {
            model.updateSettings(s.copy(nativeBotPanel = it))
        }
        GroupDivider()
        SwitchRow("Auto-recover", "Restart the game view after a crash and retry when loading fails", s.autoRecover) {
            model.updateSettings(s.copy(autoRecover = it))
        }
        GroupDivider()
        SwitchRow("Debugging access", "Lets a computer paired via USB or Wireless debugging read the game page and NIX's log", s.webDebugging) {
            model.updateSettings(s.copy(webDebugging = it))
        }
    }

    val d = model.diagnostics
    SettingsGroup("Diagnostics") {
        InfoRow("WebView", d.engineInfo)
        GroupDivider()
        InfoRow("WebGPU", d.webGpuStatus)
        GroupDivider()
        InfoRow("WebTransport", d.webTransportStatus)
        GroupDivider()
        InfoRow("Game canvas", if (d.canvasDetected) "Detected" else "Not on this page")
        GroupDivider()
        InfoRow("Bot", d.botStatus)
        GroupDivider()
        ActionRow("Run check again") { model.runDiagnostics() }
    }

    SettingsGroup("Last crash") {
        val log = model.crashLog
        if (log == null) {
            InfoRow("Status", "No crashes recorded")
        } else {
            Text(
                log,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = SroColors.TextMuted,
                maxLines = 14,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(16.dp),
            )
            GroupDivider()
            ActionRow("Clear crash log", destructive = true) { model.clearCrashLog() }
        }
    }
}
