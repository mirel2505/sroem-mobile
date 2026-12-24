package com.opensro.mobile.model

private const val SROEM_ROOT_URL = "https://play.sroem.ro"

internal fun migrateServerUrl(url: String, alreadyMigrated: Boolean): String {
    if (alreadyMigrated) return url
    return when (url.removeSuffix("/")) {
        "https://sroem.ro", "https://sroem.ddns.net",
        "http://sroem.ddns.net:5180", "https://sroem.ddns.net/play" -> SROEM_ROOT_URL
        else -> url
    }
}

enum class ServerPreset(
    val displayName: String,
    val url: String,
) {
    PLAY("Play OpenSRO", UrlSanitizer.DEFAULT_PLAY_URL),
    PORTAL("Account Portal", UrlSanitizer.DEFAULT_LOGIN_URL),
    CUSTOM("Custom Server", ""),
}

enum class OrientationMode(
    val displayName: String,
) {
    LANDSCAPE_LOCK("Landscape"),
    AUTO("Auto Rotate"),
}

/** Only the bundled, reviewed NIX fork is offered; arbitrary remote scripts are not executed. */
enum class BotScriptMode(
    val displayName: String,
) {
    OFF("Off"),
    NIX("NIX Bot"),
}

/** Physical gamepad buttons that can be bound to a game/bot key. */
enum class GamepadButton(val label: String, val keyCode: Int) {
    A("A", 96),
    B("B", 97),
    X("X", 99),
    Y("Y", 100),
    L1("L1", 102),
    R1("R1", 103),
    L2("L2", 104),
    R2("R2", 105),
    START("Start", 108),
    SELECT("Select", 109),
    DPAD_UP("D-pad ↑", 19),
    DPAD_DOWN("D-pad ↓", 20),
    DPAD_LEFT("D-pad ←", 21),
    DPAD_RIGHT("D-pad →", 22),
    ;

    companion object {
        fun fromKeyCode(keyCode: Int): GamepadButton? = entries.firstOrNull { it.keyCode == keyCode }
    }
}

object GamepadDefaults {
    /** Button -> SroKey.id. Mirrors the v1.2 hard-coded layout. */
    val BINDINGS: Map<GamepadButton, String> = mapOf(
        GamepadButton.A to "KeyG",
        GamepadButton.B to "Escape",
        GamepadButton.X to "Digit1",
        GamepadButton.Y to "Digit2",
        GamepadButton.L1 to "Digit3",
        GamepadButton.R1 to "Digit4",
        GamepadButton.L2 to "Digit5",
        GamepadButton.R2 to "F8",
        GamepadButton.START to "Tab",
        GamepadButton.SELECT to "KeyI",
        GamepadButton.DPAD_UP to "ArrowUp",
        GamepadButton.DPAD_DOWN to "ArrowDown",
        GamepadButton.DPAD_LEFT to "ArrowLeft",
        GamepadButton.DPAD_RIGHT to "ArrowRight",
    )

    fun encode(bindings: Map<GamepadButton, String>): String =
        bindings.entries.joinToString(";") { "${it.key.name}=${it.value}" }

    fun decode(raw: String?): Map<GamepadButton, String> {
        if (raw.isNullOrBlank()) return BINDINGS
        val parsed = raw.split(';').mapNotNull { pair ->
            val name = pair.substringBefore('=', "")
            val value = pair.substringAfter('=', "")
            val button = GamepadButton.entries.firstOrNull { it.name == name }
            if (button == null) null else button to value
        }.toMap()
        // Unknown/new buttons fall back to defaults; an empty value means "unbound".
        return BINDINGS + parsed
    }
}

data class AppSettings(
    val serverPreset: ServerPreset = ServerPreset.CUSTOM,
    val customUrl: String = SROEM_ROOT_URL,
    val orientationMode: OrientationMode = OrientationMode.LANDSCAPE_LOCK,
    val immersiveMode: Boolean = true,
    val keepScreenOn: Boolean = true,
    val keepAliveInBackground: Boolean = true,
    val botScriptMode: BotScriptMode = BotScriptMode.NIX,
    val showQuickHotbar: Boolean = false,
    val showSideShortcuts: Boolean = false,
    val overlayOpacity: Float = 0.72f,
    val backSendsEscape: Boolean = true,
    /** Small status pill at the top edge while the bot runs (off: nothing is drawn over the game). */
    val showStatusPill: Boolean = false,
    /** Hide NIX's in-page window and drive the bot from the native panel instead. */
    val nativeBotPanel: Boolean = true,
    /** Shrink to picture-in-picture when leaving the app while the bot is running. */
    val pictureInPicture: Boolean = true,
    /** Lets a paired adb (USB/Wireless debugging) inspect the game page, e.g. to read NIX's log. */
    val webDebugging: Boolean = true,
    val liveNotification: Boolean = true,
    val autoRecover: Boolean = true,
    val controlScale: Float = 1.0f,
    val gamepadBindings: Map<GamepadButton, String> = GamepadDefaults.BINDINGS,
    /** Local control API for an external LLM commander (tools/brain). Off by default. */
    val llmCommander: Boolean = false,
    /** Listen on all interfaces (a brain on a PC) instead of this phone only. */
    val llmRemote: Boolean = false,
    val llmPort: Int = 8765,
    val llmToken: String = "",
) {
    fun clampedOpacity(): Float = overlayOpacity.coerceIn(0.30f, 1.0f)

    fun clampedScale(): Float = controlScale.coerceIn(0.8f, 1.5f)

    fun activeUrl(): String =
        when (serverPreset) {
            ServerPreset.CUSTOM -> UrlSanitizer.sanitize(customUrl) ?: UrlSanitizer.DEFAULT_PLAY_URL
            ServerPreset.PLAY, ServerPreset.PORTAL -> serverPreset.url
        }
}

data class WebDiagnostics(
    val engineInfo: String = "Unknown",
    val webGpuStatus: String = "Not checked",
    val webTransportStatus: String = "Not checked",
    val canvasDetected: Boolean = false,
    val botStatus: String = "Not checked",
    val userAgentSummary: String = "",
)

object UrlSanitizer {
    const val DEFAULT_PLAY_URL = "https://opensro.online/play"
    const val DEFAULT_LOGIN_URL = "https://opensro.online/login"

    fun sanitize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val schemeSep = trimmed.indexOf("://")
        val normalized = if (schemeSep >= 0) {
            val scheme = trimmed.substring(0, schemeSep).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = trimmed.substring(schemeSep + 3)
            if (rest.isEmpty()) return null
            "$scheme://$rest"
        } else {
            val authorityEnd = trimmed.indexOfAny(charArrayOf('/', '?', '#'))
            val authority = if (authorityEnd >= 0) trimmed.substring(0, authorityEnd) else trimmed
            if (!isValidHostPortWithoutScheme(authority)) return null

            val hostOnly = stripPort(authority)?.lowercase() ?: return null
            val scheme = if (isLocalHost(hostOnly)) "http" else "https"
            "$scheme://$trimmed"
        }

        val host = extractHost(normalized) ?: return null
        if (host.startsWith('.') || host.endsWith('.')) return null
        if (host.any { it in "<>\"'\\`{}|^" }) return null
        return normalized
    }

    fun extractHost(url: String): String? {
        val trimmed = url.trim()
        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) return null
        val scheme = trimmed.substring(0, schemeSep).lowercase()
        if (scheme != "http" && scheme != "https") return null

        val afterScheme = trimmed.substring(schemeSep + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val authorityWithUser = if (authorityEnd >= 0) afterScheme.substring(0, authorityEnd) else afterScheme
        if (authorityWithUser.isEmpty()) return null

        val atIdx = authorityWithUser.lastIndexOf('@')
        val hostPort = if (atIdx >= 0) authorityWithUser.substring(atIdx + 1) else authorityWithUser
        if (hostPort.isEmpty()) return null

        val host = stripPort(hostPort)?.lowercase() ?: return null
        return host.takeIf { it.isNotEmpty() && !it.any { ch -> ch.isWhitespace() } }
    }

    fun isInAppHost(targetUrl: String, configuredUrl: String): Boolean {
        val host = extractHost(targetUrl) ?: return false
        if (host == "opensro.online" || host.endsWith(".opensro.online")) return true
        val configuredHost = extractHost(configuredUrl)
        return configuredHost != null && host == configuredHost
    }

    private fun isValidHostPortWithoutScheme(authority: String): Boolean {
        if (authority.isEmpty()) return false
        if (authority.startsWith("[")) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket <= 1) return false
            val after = authority.substring(closeBracket + 1)
            return after.isEmpty() || (after.startsWith(":") && isValidPort(after.substring(1)))
        }
        val colonIdx = authority.indexOf(':')
        if (colonIdx >= 0) {
            if (colonIdx == 0) return false
            val portStr = authority.substring(colonIdx + 1)
            if (!isValidPort(portStr)) return false
        }
        return true
    }

    private fun stripPort(hostPort: String): String? {
        if (hostPort.startsWith("[")) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket <= 1) return null
            return hostPort.substring(0, closeBracket + 1)
        }
        val colonIdx = hostPort.indexOf(':')
        return if (colonIdx >= 0) {
            val portStr = hostPort.substring(colonIdx + 1)
            if (!isValidPort(portStr)) return null
            hostPort.substring(0, colonIdx)
        } else {
            hostPort
        }
    }

    private fun isValidPort(portStr: String): Boolean {
        if (portStr.isEmpty() || portStr.length > 5 || !portStr.all { it.isDigit() }) return false
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..65535
    }

    private fun isLocalHost(host: String): Boolean =
        host == "localhost" ||
            host.startsWith("127.") ||
            host.startsWith("10.") ||
            host.startsWith("192.168.")
}
