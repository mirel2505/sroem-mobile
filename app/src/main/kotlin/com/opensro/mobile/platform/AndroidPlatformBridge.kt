package com.opensro.mobile.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKey
import com.opensro.mobile.model.AppSettings
import com.opensro.mobile.model.migrateServerUrl
import com.opensro.mobile.model.BotScriptMode
import com.opensro.mobile.model.GamepadDefaults
import com.opensro.mobile.model.OrientationMode
import com.opensro.mobile.model.ServerPreset
import com.opensro.mobile.model.UrlSanitizer
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

object AndroidPlatformContext {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun getOrNull(): Context? = appContext
}

class AndroidSettingsStore(context: Context) : SettingsStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): AppSettings {
        val defaults = AppSettings()
        val saved = prefs.getString(KEY_CUSTOM_URL, null) ?: defaults.customUrl
        val migrated = prefs.getBoolean(KEY_PLAY_DOMAIN_MIGRATED, false)
        val customUrl = migrateServerUrl(saved, migrated)
        if (!migrated) {
            val edit = prefs.edit().putBoolean(KEY_PLAY_DOMAIN_MIGRATED, true)
            if (customUrl != saved) edit.putString(KEY_CUSTOM_URL, customUrl)
            edit.apply()
        }
        val preset = ServerPreset.entries.firstOrNull { it.name == prefs.getString(KEY_SERVER_PRESET, null) }
            ?: defaults.serverPreset
        val orientation = OrientationMode.entries.firstOrNull { it.name == prefs.getString(KEY_ORIENTATION, null) }
            ?: OrientationMode.LANDSCAPE_LOCK
        // Old builds may have stored "OSB" (removed): fall back to the bundled NIX bot.
        val botMode = BotScriptMode.entries.firstOrNull { it.name == prefs.getString(KEY_BOT_SCRIPT_MODE, null) }
            ?: BotScriptMode.NIX

        return AppSettings(
            serverPreset = preset,
            customUrl = customUrl,
            orientationMode = orientation,
            immersiveMode = prefs.getBoolean(KEY_IMMERSIVE, true),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true),
            keepAliveInBackground = prefs.getBoolean(KEY_KEEP_ALIVE_BACKGROUND, true),
            botScriptMode = botMode,
            showQuickHotbar = prefs.getBoolean(KEY_SHOW_HOTBAR, false),
            showSideShortcuts = prefs.getBoolean(KEY_SHOW_SHORTCUTS, false),
            overlayOpacity = prefs.getFloat(KEY_OVERLAY_OPACITY, 0.72f).coerceIn(0.30f, 1.0f),
            backSendsEscape = prefs.getBoolean(KEY_BACK_SENDS_ESCAPE, true),
            showStatusPill = prefs.getBoolean(KEY_STATUS_PILL, false),
            nativeBotPanel = prefs.getBoolean(KEY_NATIVE_BOT_PANEL, true),
            pictureInPicture = prefs.getBoolean(KEY_PIP, true),
            webDebugging = prefs.getBoolean(KEY_WEB_DEBUGGING, true),
            liveNotification = prefs.getBoolean(KEY_LIVE_NOTIFICATION, true),
            autoRecover = prefs.getBoolean(KEY_AUTO_RECOVER, true),
            controlScale = prefs.getFloat(KEY_CONTROL_SCALE, 1.0f).coerceIn(0.8f, 1.5f),
            gamepadBindings = GamepadDefaults.decode(prefs.getString(KEY_GAMEPAD_BINDINGS, null)),
            llmCommander = prefs.getBoolean(KEY_LLM_COMMANDER, false),
            llmRemote = prefs.getBoolean(KEY_LLM_REMOTE, false),
            llmPort = prefs.getInt(KEY_LLM_PORT, 8765).coerceIn(1024, 65535),
            llmToken = prefs.getString(KEY_LLM_TOKEN, "").orEmpty(),
        )
    }

    override fun save(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_SERVER_PRESET, settings.serverPreset.name)
            .putString(KEY_CUSTOM_URL, settings.customUrl)
            .putString(KEY_ORIENTATION, settings.orientationMode.name)
            .putBoolean(KEY_IMMERSIVE, settings.immersiveMode)
            .putBoolean(KEY_KEEP_SCREEN_ON, settings.keepScreenOn)
            .putBoolean(KEY_KEEP_ALIVE_BACKGROUND, settings.keepAliveInBackground)
            .putString(KEY_BOT_SCRIPT_MODE, settings.botScriptMode.name)
            .putBoolean(KEY_SHOW_HOTBAR, settings.showQuickHotbar)
            .putBoolean(KEY_SHOW_SHORTCUTS, settings.showSideShortcuts)
            .putFloat(KEY_OVERLAY_OPACITY, settings.clampedOpacity())
            .putBoolean(KEY_BACK_SENDS_ESCAPE, settings.backSendsEscape)
            .putBoolean(KEY_STATUS_PILL, settings.showStatusPill)
            .putBoolean(KEY_NATIVE_BOT_PANEL, settings.nativeBotPanel)
            .putBoolean(KEY_PIP, settings.pictureInPicture)
            .putBoolean(KEY_WEB_DEBUGGING, settings.webDebugging)
            .putBoolean(KEY_LIVE_NOTIFICATION, settings.liveNotification)
            .putBoolean(KEY_AUTO_RECOVER, settings.autoRecover)
            .putFloat(KEY_CONTROL_SCALE, settings.clampedScale())
            .putString(KEY_GAMEPAD_BINDINGS, GamepadDefaults.encode(settings.gamepadBindings))
            .putBoolean(KEY_LLM_COMMANDER, settings.llmCommander)
            .putBoolean(KEY_LLM_REMOTE, settings.llmRemote)
            .putInt(KEY_LLM_PORT, settings.llmPort.coerceIn(1024, 65535))
            .putString(KEY_LLM_TOKEN, settings.llmToken)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "opensro_prefs"
        const val KEY_LLM_COMMANDER = "llm_commander"
        const val KEY_LLM_REMOTE = "llm_remote"
        const val KEY_LLM_PORT = "llm_port"
        const val KEY_LLM_TOKEN = "llm_token"
        const val KEY_SERVER_PRESET = "server_preset"
        const val KEY_CUSTOM_URL = "custom_url"
        const val KEY_PLAY_DOMAIN_MIGRATED = "sroem_play_domain_migrated"
        const val KEY_ORIENTATION = "orientation_mode"
        const val KEY_IMMERSIVE = "immersive_mode"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_KEEP_ALIVE_BACKGROUND = "keep_alive_background"
        const val KEY_BOT_SCRIPT_MODE = "bot_script_mode"
        const val KEY_SHOW_HOTBAR = "show_quick_hotbar"
        const val KEY_SHOW_SHORTCUTS = "show_side_shortcuts"
        const val KEY_OVERLAY_OPACITY = "overlay_opacity"
        const val KEY_BACK_SENDS_ESCAPE = "back_sends_escape"
        const val KEY_STATUS_PILL = "status_pill"
        const val KEY_NATIVE_BOT_PANEL = "native_bot_panel"
        const val KEY_PIP = "picture_in_picture"
        const val KEY_WEB_DEBUGGING = "web_debugging"
        const val KEY_LIVE_NOTIFICATION = "live_notification"
        const val KEY_AUTO_RECOVER = "auto_recover"
        const val KEY_CONTROL_SCALE = "control_scale"
        const val KEY_GAMEPAD_BINDINGS = "gamepad_bindings"
    }
}

/**
 * The NIX fork bundled in assets (built from third_party/opensro-bot-lean via tools/build-nix.sh).
 * The injection script is ~3 MB, so it is prepared once, off the main thread, at app start.
 */
object BundledBot {
    private const val ASSET_PATH = "userscripts/nix.user.js"
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var injection: String? = null

    @Volatile
    var version: String? = null
        private set

    fun preload(context: Context) {
        val app = context.applicationContext
        executor.execute { runCatching { load(app) } }
    }

    /** Blocks only if [preload] has not finished yet. */
    fun injectionJs(context: Context): String? = injection ?: synchronized(this) { injection ?: load(context.applicationContext) }

    @Synchronized
    private fun load(context: Context): String? {
        injection?.let { return it }
        val source = runCatching {
            context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return null
        version = SroInputBridge.parseUserscriptVersion(source.take(4096))
        return SroInputBridge.inlineBotInjectionJs(source).also { injection = it }
    }
}

class GameWebView(context: Context) : WebView(context) {
    @Volatile
    var keepAliveInBackground: Boolean = true

    /** Pretend to stay visible so the game loop and bot timers are not throttled in background. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        if (keepAliveInBackground && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }
}

class AndroidGameWebViewActions(
    private val webView: WebView,
) : GameWebViewActions {
    @Volatile
    private var destroyed = false

    fun markDestroyed() {
        destroyed = true
    }

    private inline fun runOnWebViewThread(crossinline block: () -> Unit) {
        if (destroyed) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            webView.post { if (!destroyed) block() }
        }
    }

    override fun loadUrl(url: String) {
        val sanitized = UrlSanitizer.sanitize(url) ?: return
        runOnWebViewThread { webView.loadUrl(sanitized) }
    }

    override fun reload() {
        runOnWebViewThread { webView.reload() }
    }

    override fun canGoBack(): Boolean = !destroyed && webView.canGoBack()

    override fun goBack() {
        runOnWebViewThread { if (webView.canGoBack()) webView.goBack() }
    }

    override fun evaluateJs(script: String, onResult: ((String?) -> Unit)?) {
        if (destroyed) {
            onResult?.invoke(null)
            return
        }
        runOnWebViewThread { webView.evaluateJavascript(script) { value -> onResult?.invoke(value) } }
    }

    override fun clearCache() {
        runOnWebViewThread { webView.clearCache(true) }
    }

    override fun sendNativeKey(key: SroKey, down: Boolean, shift: Boolean) {
        val keyCode = KeyEvent.keyCodeFromString("KEYCODE_" + nativeName(key))
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return
        val meta = if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        runOnWebViewThread {
            if (!webView.hasFocus()) webView.requestFocus()
            val now = SystemClock.uptimeMillis()
            val action = if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
            webView.dispatchKeyEvent(KeyEvent(now, now, action, keyCode, 0, meta))
        }
    }

    private fun nativeName(key: SroKey): String = when {
        key.domCode.startsWith("Key") -> key.domCode.removePrefix("Key")
        key.domCode.startsWith("Digit") -> key.domCode.removePrefix("Digit")
        key.domCode == "Escape" -> "ESCAPE"
        key.domCode == "Enter" -> "ENTER"
        key.domCode == "Tab" -> "TAB"
        key.domCode == "ArrowUp" -> "DPAD_UP"
        key.domCode == "ArrowDown" -> "DPAD_DOWN"
        key.domCode == "ArrowLeft" -> "DPAD_LEFT"
        key.domCode == "ArrowRight" -> "DPAD_RIGHT"
        else -> key.domCode.uppercase() // F1..F12
    }

    fun flushCookies() {
        runOnWebViewThread { CookieManager.getInstance().flush() }
    }
}

fun platformEngineSummary(): String {
    val context = AndroidPlatformContext.getOrNull() ?: return "Android WebView"
    val pkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull() ?: return "Android WebView"
    val version = pkg.versionName?.takeIf { it.isNotBlank() }
    return if (version != null) "${pkg.packageName} $version" else pkg.packageName
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlatformGameWebView(
    initialUrl: String,
    configuredUrl: String,
    keepAliveInBackground: Boolean,
    botScriptMode: BotScriptMode,
    onControllerReady: (GameWebViewActions) -> Unit,
    onUrlChanged: (String) -> Unit,
    onLoadingChanged: (Boolean, Int) -> Unit,
    onPageError: (String?) -> Unit,
    onRenderProcessCrashed: () -> Unit,
    modifier: Modifier = Modifier,
    onPageStarted: (String?) -> Unit = {},
) {
    val delivery = (androidx.activity.compose.LocalActivity.current as? com.opensro.mobile.RealGameActivity)?.delivery
    val latestConfiguredUrl by rememberUpdatedState(configuredUrl)
    val latestOnUrlChanged by rememberUpdatedState(onUrlChanged)
    val latestOnLoadingChanged by rememberUpdatedState(onLoadingChanged)
    val latestOnPageError by rememberUpdatedState(onPageError)
    val latestOnRenderProcessCrashed by rememberUpdatedState(onRenderProcessCrashed)
    val latestOnPageStarted by rememberUpdatedState(onPageStarted)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            GameWebView(context).apply {
                this.keepAliveInBackground = keepAliveInBackground
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !keepAliveInBackground)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(Color.parseColor("#0B1118"))
                // No LAYER_TYPE_HARDWARE: on a WebView it renders every frame into an extra
                // offscreen texture, which roughly doubles GPU work for a full-screen 3D game.
                isFocusable = true
                isFocusableInTouchMode = true
                isHorizontalScrollBarEnabled = false
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(true)
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString = userAgentString.replace("; wv", "")
                }

                val gameWebView = this
                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(gameWebView, true)
                }

                // Inject the bot directly at document start (no blocking XHR, no remote code).
                val injection = if (botScriptMode == BotScriptMode.NIX) BundledBot.injectionJs(context) else null
                val documentStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                if (documentStartSupported) {
                    // Always on, bot or not: repairs the client's stuck-touch camera bug.
                    WebViewCompat.addDocumentStartJavaScript(this, SroInputBridge.TOUCH_GUARD_JS, setOf("*"))
                }
                if (injection != null && documentStartSupported) {
                    WebViewCompat.addDocumentStartJavaScript(this, injection, setOf("*"))
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val path = request.url?.path.orEmpty()
                        if (!path.startsWith(SroInputBridge.VIRTUAL_NAVDATA_PREFIX)) return delivery?.intercept(request)
                        val fileName = SroInputBridge.sanitizeNavdataFilename(path)
                        val stream = fileName?.let {
                            runCatching { view.context.applicationContext.assets.open("worlddata/nav/$it") }.getOrNull()
                        }
                        return if (stream != null) {
                            WebResourceResponse("application/octet-stream", null, 200, "OK", mapOf("Cache-Control" to "max-age=86400"), stream)
                        } else {
                            WebResourceResponse("application/octet-stream", null, 404, "Not Found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))
                        }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url?.toString().orEmpty()
                        if (target.isEmpty()) return false
                        if (UrlSanitizer.isInAppHost(target, latestConfiguredUrl)) return false
                        openExternalUri(view.context, request.url)
                        return true
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        latestOnPageError(null)
                        latestOnPageStarted(url)
                        if (!url.isNullOrBlank()) latestOnUrlChanged(url)
                        latestOnLoadingChanged(true, 10)
                        // Fallback for very old WebViews: inject as early as we can.
                        if (!documentStartSupported) view.evaluateJavascript(SroInputBridge.TOUCH_GUARD_JS, null)
                        if (injection != null && !documentStartSupported) view.evaluateJavascript(injection, null)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (!url.isNullOrBlank()) latestOnUrlChanged(url)
                        latestOnLoadingChanged(false, 100)
                        CookieManager.getInstance().flush()
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) {
                            val detail = error.description?.toString()?.takeIf { it.isNotBlank() }
                                ?: "Network error (${error.errorCode})"
                            latestOnPageError(detail)
                        }
                    }

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        // This WebView is now unusable. The caller swaps in a fresh instance
                        // (Compose key change), whose onRelease destroys this one.
                        (view.tag as? AndroidGameWebViewActions)?.markDestroyed()
                        latestOnRenderProcessCrashed()
                        return true
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) {
                        latestOnLoadingChanged(newProgress < 100, newProgress)
                    }

                    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        // A throwaway WebView only used to learn the popup's target URL; always destroyed.
                        val child = WebView(view.context)
                        var released = false
                        val release = {
                            if (!released) {
                                released = true
                                child.stopLoading()
                                child.destroy()
                            }
                        }
                        child.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(childView: WebView, request: WebResourceRequest): Boolean {
                                val target = request.url?.toString().orEmpty()
                                if (target.isNotEmpty()) {
                                    if (UrlSanitizer.isInAppHost(target, latestConfiguredUrl)) {
                                        view.loadUrl(target)
                                    } else {
                                        openExternalUri(view.context, request.url)
                                    }
                                }
                                childView.post { release() }
                                return true
                            }
                        }
                        transport.webView = child
                        resultMsg.sendToTarget()
                        Handler(Looper.getMainLooper()).postDelayed({ release() }, POPUP_TIMEOUT_MS)
                        return true
                    }

                    override fun onPermissionRequest(request: PermissionRequest?) {
                        if (request == null) return
                        val requested = request.resources ?: emptyArray()
                        val safe = requested.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
                        if (safe.isNotEmpty() && safe.size == requested.size) request.grant(safe) else request.deny()
                    }
                }

                val actions = AndroidGameWebViewActions(this)
                tag = actions
                onControllerReady(actions)
                loadUrl(UrlSanitizer.sanitize(initialUrl) ?: UrlSanitizer.DEFAULT_PLAY_URL)
            }
        },
        update = { webView ->
            // Runs on every recomposition of the caller: only touch the WebView when something changed.
            if (webView.keepAliveInBackground != keepAliveInBackground) {
                webView.keepAliveInBackground = keepAliveInBackground
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !keepAliveInBackground)
            }
        },
        onRelease = { webView ->
            (webView.tag as? AndroidGameWebViewActions)?.markDestroyed()
            webView.keepAliveInBackground = false
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private const val POPUP_TIMEOUT_MS = 15_000L

private fun openExternalUri(context: Context, uri: Uri?) {
    if (uri == null) return
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
