package com.opensro.mobile.session

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.CopyOnWriteArraySet

/** Actions that can be triggered from outside the game screen (e.g. notification buttons). */
enum class SessionAction { TOGGLE_BOT, STOP_BOT, GO_TO_TOWN }

/**
 * Process-wide bridge between the game WebView (owned by the activity) and the
 * foreground service. The UI reads [telemetry] as Compose state; the service
 * subscribes with [addListener]. Everything runs on the main thread.
 */
object GameSession {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(BotTelemetry?) -> Unit>()

    var telemetry: BotTelemetry? by mutableStateOf(null)
        private set

    /** Mirrors the user's "live notification" setting for the foreground service. */
    @Volatile
    var liveNotification: Boolean = true

    /** Installed by the game screen while a WebView exists. */
    @Volatile
    var actionHandler: ((SessionAction) -> Unit)? = null

    fun publish(value: BotTelemetry?) {
        runOnMain {
            if (value == telemetry) return@runOnMain // unchanged sample: no recomposition, no listeners
            telemetry = value
            listeners.forEach { it(value) }
        }
    }

    fun addListener(listener: (BotTelemetry?) -> Unit) {
        listeners += listener
        runOnMain { listener(telemetry) }
    }

    fun removeListener(listener: (BotTelemetry?) -> Unit) {
        listeners -= listener
    }

    /** Returns false when no game screen is alive to handle it. */
    fun dispatch(action: SessionAction): Boolean {
        val handler = actionHandler ?: return false
        runOnMain { handler(action) }
        return true
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
