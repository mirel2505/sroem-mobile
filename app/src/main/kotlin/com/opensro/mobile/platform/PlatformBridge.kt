package com.opensro.mobile.platform

import com.opensro.mobile.input.SroInputBridge
import com.opensro.mobile.input.SroKey
import com.opensro.mobile.input.SroKeys
import com.opensro.mobile.model.AppSettings

enum class BotHotkeyAction(val key: SroKey, val shift: Boolean = false) {
    TOGGLE_F8(SroKeys.BOT_TOGGLE),
    MINIMIZE_F6(SroKeys.BOT_MINIMIZE),
    FOLD_F7(SroKeys.BOT_FOLD),
    HIDE_SHIFT_F7(SroKeys.BOT_FOLD, shift = true),
}

interface GameWebViewActions {
    fun loadUrl(url: String)

    fun reload()

    fun canGoBack(): Boolean

    fun goBack()

    fun evaluateJs(
        script: String,
        onResult: ((String?) -> Unit)? = null,
    )

    fun clearCache()

    /** Dispatches a real (trusted) Android key event into the WebView. */
    fun sendNativeKey(key: SroKey, down: Boolean, shift: Boolean = false)

    fun sendNativeKeyTap(key: SroKey, shift: Boolean = false) {
        sendNativeKey(key, down = true, shift = shift)
        sendNativeKey(key, down = false, shift = shift)
    }

    fun sendKeyTap(key: SroKey) {
        if (key.nativeOnly) sendNativeKeyTap(key) else evaluateJs(SroInputBridge.tapKeyJs(key))
    }

    fun sendKeyState(
        key: SroKey,
        down: Boolean,
    ) {
        if (key.nativeOnly) sendNativeKey(key, down) else evaluateJs(SroInputBridge.keyEventJs(key, down))
    }

    fun sendZoom(deltaY: Int) {
        evaluateJs(SroInputBridge.zoomWheelJs(deltaY))
    }

    fun sendBotHotkey(action: BotHotkeyAction) = sendNativeKeyTap(action.key, action.shift)
}

interface SettingsStore {
    fun load(): AppSettings

    fun save(settings: AppSettings)
}
