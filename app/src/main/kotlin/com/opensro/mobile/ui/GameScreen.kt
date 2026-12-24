package com.opensro.mobile.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.BotScriptMode
import com.opensro.mobile.platform.BundledBot
import com.opensro.mobile.platform.GameWebViewActions
import com.opensro.mobile.platform.PlatformGameWebView
import com.opensro.mobile.session.GameSession
import com.opensro.mobile.session.SessionAction
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val CRASH_WINDOW_MS = 10 * 60_000L
private const val MAX_AUTO_RESTARTS = 3
private val RETRY_DELAYS_S = listOf(5, 10, 20, 40, 60)

@Composable
fun GameScreen(
    model: GameModel,
    host: PanelHost,
    inPictureInPicture: Boolean,
    panelToggleRequests: Int,
    registerBackHandler: ((() -> Boolean)) -> Unit,
    onControllerChanged: (GameWebViewActions?) -> Unit,
) {
    val settings = model.settings
    val haptics = rememberHaptics()

    var hasLoadedOnce by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var currentUrl by remember { mutableStateOf(settings.activeUrl()) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var retryAttempt by remember { mutableIntStateOf(0) }
    var retryCountdown by remember { mutableStateOf<Int?>(null) }
    val crashTimes = remember { mutableStateListOf<Long>() }
    var crashLoop by remember { mutableStateOf(false) }
    var gripOffsetY by remember { mutableFloatStateOf(Float.NaN) }
    val snackbar = remember { SnackbarHostState() }

    // Publish the controller to the activity (gamepad, cookies).
    LaunchedEffect(model.controller) { onControllerChanged(model.controller) }

    // Notification / tile actions.
    DisposableEffect(model) {
        GameSession.actionHandler = { action ->
            when (action) {
                SessionAction.TOGGLE_BOT -> model.toggleBot(haptics)
                SessionAction.STOP_BOT -> model.stopBot()
                SessionAction.GO_TO_TOWN -> model.goToTown()
            }
        }
        onDispose {
            GameSession.actionHandler = null
            GameSession.publish(null)
        }
    }

    // Live telemetry: faster while the panel is open.
    LaunchedEffect(model.controller) {
        if (model.controller == null) return@LaunchedEffect
        while (true) {
            model.pollTelemetry()
            // Every sample runs JS on the game's main thread: keep it light unless the stats are on screen.
            delay(if (model.panelOpen && model.panelPage == PanelPage.BOT) 2_000 else 5_000)
        }
    }

    // Gamepad "open panel" binding.
    LaunchedEffect(panelToggleRequests) {
        if (panelToggleRequests > 0) model.panelOpen = !model.panelOpen
    }

    // Snackbar messages.
    LaunchedEffect(model.message) {
        val text = model.message ?: return@LaunchedEffect
        model.message = null
        // NIX refuses to hunt in town without a spot: offer a shortcut to the spot finder.
        val needsSpot = text.contains("hunting spot", ignoreCase = true)
        val result = snackbar.showSnackbar(text, actionLabel = if (needsSpot) "Pick spot" else null, withDismissAction = needsSpot)
        if (result == SnackbarResult.ActionPerformed) {
            model.panelPage = PanelPage.FARM
            model.panelOpen = true
        }
    }

    // Auto-retry failed page loads with backoff.
    LaunchedEffect(pageError, settings.autoRecover) {
        retryCountdown = null
        if (pageError == null || !settings.autoRecover) return@LaunchedEffect
        val wait = RETRY_DELAYS_S[retryAttempt.coerceAtMost(RETRY_DELAYS_S.lastIndex)]
        for (s in wait downTo 1) {
            retryCountdown = s
            delay(1_000)
        }
        retryCountdown = null
        retryAttempt++
        pageError = null
        model.controller?.loadUrl(settings.activeUrl())
    }

    LaunchedEffect(model.panelOpen, settings.backSendsEscape, currentUrl) {
        registerBackHandler {
            val c = model.controller
            when {
                model.panelOpen -> {
                    model.panelOpen = false
                    true
                }
                !currentUrl.contains("/play") && c?.canGoBack() == true -> {
                    c.goBack()
                    true
                }
                else -> {
                    if (settings.backSendsEscape) c?.sendKeyTap(SroKeys.ESCAPE)
                    false
                }
            }
        }
    }

    fun restartAfterCrash() {
        crashLoop = false
        pageError = null
        model.recreateWebView()
    }

    OpenSroTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(SroColors.Background),
        ) {
            val panelWidth = min(maxWidth * 0.72f, 600.dp)

            if (!crashLoop) {
                key(model.webGeneration) {
                    PlatformGameWebView(
                        initialUrl = settings.activeUrl(),
                        configuredUrl = settings.activeUrl(),
                        keepAliveInBackground = settings.keepAliveInBackground,
                        botScriptMode = settings.botScriptMode,
                        onControllerReady = { model.controller = it },
                        onUrlChanged = { currentUrl = it },
                        onLoadingChanged = { loading, progress ->
                            loadProgress = progress
                            if (!loading && progress >= 90 && pageError == null) {
                                hasLoadedOnce = true
                                retryAttempt = 0
                            }
                        },
                        onPageError = { err -> pageError = err },
                        onRenderProcessCrashed = {
                            val now = SystemClock.elapsedRealtime()
                            crashTimes.removeAll { now - it > CRASH_WINDOW_MS }
                            crashTimes += now
                            if (settings.autoRecover && crashTimes.size <= MAX_AUTO_RESTARTS) {
                                model.notify("The game view crashed and was restarted.")
                                model.recreateWebView()
                            } else {
                                // Unmount the dead WebView and let the user decide.
                                model.controller = null
                                GameSession.publish(null)
                                crashLoop = true
                            }
                        },
                        onPageStarted = { model.onPageStarted() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            val chromeVisible = !inPictureInPicture && hasLoadedOnce && pageError == null && !crashLoop

            // Optional touch controls.
            if (chromeVisible && !model.panelOpen && settings.showQuickHotbar) {
                QuickHotbarOverlay(
                    opacity = settings.clampedOpacity(),
                    onTapKey = { model.sendKey(it) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(bottom = 8.dp)
                        .graphicsLayer {
                            scaleX = settings.clampedScale()
                            scaleY = settings.clampedScale()
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        },
                )
            }
            if (chromeVisible && !model.panelOpen && settings.showSideShortcuts) {
                SideShortcutsOverlay(
                    opacity = settings.clampedOpacity(),
                    onTapKey = { model.sendKey(it) },
                    onHoldKey = { k, down -> model.controller?.sendKeyState(k, down) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(end = 8.dp)
                        .graphicsLayer {
                            scaleX = settings.clampedScale()
                            scaleY = settings.clampedScale()
                            transformOrigin = TransformOrigin(1f, 0.5f)
                        },
                )
            }

            if (chromeVisible && !model.panelOpen && settings.showStatusPill) {
                LiveStatusPill(
                    onClick = {
                        model.panelPage = PanelPage.BOT
                        model.panelOpen = true
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = 6.dp),
                )
            }

            if (chromeVisible && !model.panelOpen) {
                val maxY = constraints.maxHeight.toFloat()
                val y = if (gripOffsetY.isNaN()) maxY * 0.30f else gripOffsetY
                EdgeGrip(
                    running = { settings.botScriptMode == BotScriptMode.NIX && GameSession.telemetry?.running == true },
                    onOpen = { model.panelOpen = true },
                    onMove = { dy -> gripOffsetY = (y + dy).coerceIn(0f, maxY - 200f) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset { IntOffset(0, y.roundToInt()) },
                )
            }

            AnimatedVisibility(
                visible = !hasLoadedOnce && pageError == null && !crashLoop,
                enter = fadeIn(),
                exit = fadeOut(tween(450)),
            ) {
                BootScreen(progress = loadProgress, botVersion = if (settings.botScriptMode == BotScriptMode.NIX) BundledBot.version else null)
            }

            if (!inPictureInPicture && crashLoop) {
                RecoveryScreen(
                    title = "The game keeps crashing",
                    detail = "The game's graphics process stopped ${crashTimes.size} times in the last 10 minutes. " +
                        "Updating Android System WebView or Chrome usually fixes this.",
                    retryInSeconds = null,
                    onRetry = { crashTimes.clear(); restartAfterCrash() },
                    onOpenPanel = { model.panelPage = PanelPage.SYSTEM; model.panelOpen = true },
                )
            } else if (!inPictureInPicture && pageError != null) {
                RecoveryScreen(
                    title = "Can't reach the game",
                    detail = pageError.orEmpty(),
                    retryInSeconds = retryCountdown,
                    onRetry = {
                        pageError = null
                        model.controller?.loadUrl(settings.activeUrl())
                    },
                    onOpenPanel = { model.panelPage = PanelPage.SERVER; model.panelOpen = true },
                )
            }

            // Scrim + slide-in control panel.
            AnimatedVisibility(
                visible = model.panelOpen && !inPictureInPicture,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(200)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SroColors.Scrim)
                        .clickable(interactionSource = null, indication = null) { model.panelOpen = false },
                )
            }
            AnimatedVisibility(
                visible = model.panelOpen && !inPictureInPicture,
                enter = slideInHorizontally(tween(260)) { -it },
                exit = slideOutHorizontally(tween(220)) { -it },
            ) {
                ControlPanel(
                    model = model,
                    host = host,
                    modifier = Modifier
                        .width(panelWidth)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)),
                )
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = 12.dp),
            )
        }
    }
}

/** Reads live telemetry in its own scope so stat updates don't recompose the whole game screen. */
@Composable
private fun LiveStatusPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = GameSession.telemetry
    if (t?.running == true) StatusPill(t = t, onClick = onClick, modifier = modifier)
}
