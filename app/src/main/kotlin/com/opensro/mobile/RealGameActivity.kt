package com.opensro.mobile

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.opensro.mobile.delivery.GameDataGate
import com.opensro.mobile.delivery.GameDelivery
import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.AppSettings
import com.opensro.mobile.model.GamepadButton
import com.opensro.mobile.model.OrientationMode
import com.opensro.mobile.platform.AndroidGameWebViewActions
import com.opensro.mobile.platform.AndroidSettingsStore
import com.opensro.mobile.platform.GameWebViewActions
import com.opensro.mobile.session.BotTelemetry
import com.opensro.mobile.session.GameSession
import com.opensro.mobile.ui.BINDING_OPEN_PANEL
import com.opensro.mobile.ui.GameModel
import com.opensro.mobile.ui.GameScreen
import com.opensro.mobile.ui.PanelHost
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * The game: the official OpenSRO web client in a WebView, with the bundled NIX bot
 * injected and a native control panel.
 */
class RealGameActivity : ComponentActivity() {
    internal val delivery by lazy { androidx.lifecycle.ViewModelProvider(this)[GameDelivery::class.java] }
    internal val updater by lazy { androidx.lifecycle.ViewModelProvider(this)[ReleaseUpdater::class.java] }
    private lateinit var model: GameModel
    private var controller: GameWebViewActions? = null
    private var backHandler: (() -> Boolean)? = null
    private var lastBackPressMs = 0L
    private var inPip by mutableStateOf(false)
    private var panelToggleRequests by mutableIntStateOf(0)
    private var lastPipEligible: Boolean? = null
    private var pendingExportJson: String? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingExportJson
            pendingExportJson = null
            if (uri == null || json == null) return@registerForActivityResult
            val ok = runCatching {
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) } != null
            }.getOrDefault(false)
            model.notify(if (ok) "NIX settings backed up." else "Couldn't write the backup file.")
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val text = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    // Backups are small; refuse anything unreasonable.
                    val bytes = input.readAtMost(MAX_BACKUP_BYTES + 1)
                    if (bytes.size > MAX_BACKUP_BYTES) null else String(bytes, Charsets.UTF_8)
                }
            }.getOrNull()
            if (text == null) model.notify("Couldn't read that file.") else model.importProfile(text)
        }

    private val telemetryListener: (BotTelemetry?) -> Unit = { updatePipParams() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        model = GameModel(
            appContext = applicationContext,
            settingsStore = AndroidSettingsStore(applicationContext),
            onApplyWindowSettings = { applyWindowSettings(it) },
        )
        applyWindowSettings(model.settings, force = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (backHandler?.invoke() == true) return
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPressMs < EXIT_CONFIRM_WINDOW_MS) {
                    finish()
                } else {
                    lastBackPressMs = now
                    Toast.makeText(this@RealGameActivity, "Press back again to leave the game", Toast.LENGTH_SHORT).show()
                }
            }
        })

        val host = PanelHost(
            onOpenBatterySettings = ::openBatteryOptimizationSettings,
            onExportProfile = {
                model.exportProfile { fileName, json ->
                    pendingExportJson = json
                    runCatching { exportLauncher.launch(fileName) }
                }
            },
            onImportProfile = { runCatching { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) } },
        )

        setContent {
            UpdatePrompt(updater, inPip)
            // Do not compose GameDataGate (including its startup LaunchedEffect)
            // until the first release check has positively confirmed this APK.
            if (!updater.startup.allowsGameData()) {
                StartupCheck(updater) { finish() }
                return@setContent
            }
            if (delivery.accepted && delivery.downloadMode != null) {
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    if (model.settings.keepAliveInBackground) KeepAliveService.start(this@RealGameActivity)
                }
                if (delivery.playing) androidx.compose.runtime.LaunchedEffect(Unit) { requestNotificationPermissionIfNeeded() }
            }
            GameDataGate(delivery, model.settings.activeUrl()) {
                GameScreen(
                    model = model,
                    host = host,
                    inPictureInPicture = inPip,
                    panelToggleRequests = panelToggleRequests,
                    registerBackHandler = { backHandler = it },
                    onControllerChanged = { controller = it },
                )
            }
        }

        GameSession.addListener(telemetryListener)
    }

    override fun onResume() {
        super.onResume()
        // Once per return to the app (e.g. after "Quit" in the notification), not per settings change.
        if (updater.startup.allowsGameData() && delivery.accepted && delivery.downloadMode != null && model.settings.keepAliveInBackground) KeepAliveService.start(this)
        applySystemBars(model.settings)
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        (controller as? AndroidGameWebViewActions)?.flushCookies()
        super.onPause()
    }

    override fun onDestroy() {
        touchHandler.removeCallbacks(releaseStaleTouches)
        GameSession.removeListener(telemetryListener)
        model.brainServer.stop() // the next activity binds the port again
        if (isFinishing) KeepAliveService.stop(this)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Only re-hide the bars (popups/keyboard can bring them back); nothing heavier.
        if (hasFocus && model.settings.immersiveMode) applySystemBars(model.settings)
    }

    // ---------------------------------------------------------------- PiP

    private fun pipEligible(): Boolean =
        model.settings.pictureInPicture && GameSession.telemetry?.running == true &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun pipParams(eligible: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(eligible).setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    /** On Android 12+ PiP is entered automatically (smooth system animation) while the bot runs. */
    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val eligible = pipEligible()
        if (eligible == lastPipEligible) return
        lastPipEligible = eligible
        runCatching { setPictureInPictureParams(pipParams(eligible)) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && pipEligible()) {
            runCatching { enterPictureInPictureMode(pipParams(true)) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) model.panelOpen = false
    }

    // ---------------------------------------------------------------- Touch repair

    private val touchHandler = Handler(Looper.getMainLooper())
    private val releaseStaleTouches = Runnable {
        controller?.evaluateJs(SroInputBridge.RELEASE_STALE_TOUCHES_JS)
    }

    /**
     * Once every finger is lifted, ask the page to cancel any touch it never saw end
     * (see SroInputBridge.TOUCH_GUARD_JS). Delayed so in-flight pointerups land first.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> touchHandler.removeCallbacks(releaseStaleTouches)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchHandler.removeCallbacks(releaseStaleTouches)
                touchHandler.postDelayed(releaseStaleTouches, STALE_TOUCH_DELAY_MS)
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---------------------------------------------------------------- Gamepad

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleGamepad(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleGamepad(event: KeyEvent): Boolean {
        val source = event.source
        val isGamepad = (source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (source and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!isGamepad) return false
        val button = GamepadButton.fromKeyCode(event.keyCode) ?: return false
        val bindingId = model.settings.gamepadBindings[button].orEmpty()
        // While the panel is open, the D-pad and A navigate it (except the panel toggle itself).
        if (model.panelOpen && bindingId != BINDING_OPEN_PANEL && event.keyCode in DPAD_AND_CONFIRM) return false
        if (bindingId.isEmpty()) return false

        if (bindingId == BINDING_OPEN_PANEL) {
            if (event.action == KeyEvent.ACTION_UP) panelToggleRequests++
            return true
        }
        val key = SroKeys.byId(bindingId) ?: return false
        val c = controller ?: return true
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) c.sendKeyState(key, down = true)
            KeyEvent.ACTION_UP -> c.sendKeyState(key, down = false)
        }
        return true
    }

    // ---------------------------------------------------------------- Window

    private var appliedSettings: AppSettings? = null

    /**
     * Applies only what changed: settings updates arrive on every slider movement, and
     * restarting the foreground service or resetting window flags each time causes jank.
     */
    private fun applyWindowSettings(settings: AppSettings, force: Boolean = false) {
        val prev = appliedSettings.takeUnless { force }
        appliedSettings = settings

        if (prev == null || prev.keepAliveInBackground != settings.keepAliveInBackground) {
            if (updater.startup.allowsGameData() && delivery.accepted && delivery.downloadMode != null && settings.keepAliveInBackground) KeepAliveService.start(this) else KeepAliveService.stop(this)
        }

        if (prev == null || prev.orientationMode != settings.orientationMode) {
            val orientation = when (settings.orientationMode) {
                OrientationMode.LANDSCAPE_LOCK -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            if (requestedOrientation != orientation) requestedOrientation = orientation
        }

        if (prev == null || prev.keepScreenOn != settings.keepScreenOn) {
            if (settings.keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        if (prev == null || prev.immersiveMode != settings.immersiveMode) applySystemBars(settings)

        if (prev == null || prev.webDebugging != settings.webDebugging) {
            // Only reachable through an adb connection the user has paired; off = no inspection at all.
            runCatching { android.webkit.WebView.setWebContentsDebuggingEnabled(settings.webDebugging) }
        }

        if (prev == null || prev.pictureInPicture != settings.pictureInPicture) {
            lastPipEligible = null
            updatePipParams()
        }
    }

    private fun applySystemBars(settings: AppSettings) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && settings.immersiveMode) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (window.attributes.layoutInDisplayCutoutMode != cutout) {
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = cutout }
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (settings.immersiveMode) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openBatteryOptimizationSettings() {
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            .onFailure { runCatching { startActivity(appDetails) } }
    }

    private companion object {
        const val EXIT_CONFIRM_WINDOW_MS = 2000L
        const val MAX_BACKUP_BYTES = 4 * 1024 * 1024
        const val STALE_TOUCH_DELAY_MS = 600L
        val DPAD_AND_CONFIRM = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_A,
        )
    }
}

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}
