package com.opensro.mobile.session

import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The LLM commander's door into the bot: a tiny HTTP server the external brain (tools/brain) calls.
 *
 * - `GET  /v1/health`            app name and whether the bot page answers (no secrets)
 * - `GET  /v1/state?since=N`     SROLean.brain.state(N): one compact snapshot
 * - `POST /v1/act {action,args}` SROLean.brain.act(action, args)
 *
 * Every request needs `Authorization: Bearer <token>`. It listens on 127.0.0.1 unless [remote] is on (then on all
 * interfaces, for a brain on a PC). The page decides what an action may do; this class only carries JSON.
 */
class BrainServer(
    private val evaluate: (script: String, onResult: (String?) -> Unit) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private var socket: ServerSocket? = null
    private var acceptor: Thread? = null
    @Volatile private var token: String = ""
    @Volatile var lastError: String = ""
        private set
    @Volatile var requests: Long = 0
        private set

    val running: Boolean get() = socket?.isClosed == false

    /** The port actually listened on: the configured one, or the next free one when it is taken. */
    @Volatile var port: Int = 0
        private set

    @Synchronized
    fun start(port: Int, token: String, remote: Boolean) {
        stop()
        this.token = token
        try {
            val bind = if (remote) InetAddress.getByName("0.0.0.0") else InetAddress.getByName("127.0.0.1")
            // Another app can hold the port (seen live: EADDRINUSE on 8765). Try the next ten before giving up.
            var server: ServerSocket? = null
            var lastFailure: Exception? = null
            for (candidate in port..(port + 10).coerceAtMost(65535)) {
                val attempt = ServerSocket()
                attempt.reuseAddress = true
                try {
                    attempt.bind(InetSocketAddress(bind, candidate), 16)
                    server = attempt
                    this.port = candidate
                    break
                } catch (e: Exception) {
                    runCatching { attempt.close() }
                    lastFailure = e
                }
            }
            if (server == null) throw lastFailure ?: IllegalStateException("no free port")
            socket = server
            lastError = ""
            acceptor = Thread({
                while (!server.isClosed) {
                    val client = try { server.accept() } catch (_: Exception) { break }
                    // Never let one connection take the app down: a client that hangs up mid-answer (a timed-out
                    // poll) makes the write throw, and an uncaught throw on any thread kills the process.
                    pool.execute { try { serve(client) } catch (t: Throwable) { lastError = "Request failed: ${t.javaClass.simpleName}"; runCatching { client.close() } } }
                }
            }, "llm-commander").apply { isDaemon = true; start() }
        } catch (e: Exception) {
            lastError = "Could not listen on ports $port-${port + 10}: ${e.message}"
            socket = null
        }
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        acceptor = null
    }

    private fun serve(client: Socket) {
        client.use { s ->
            s.soTimeout = 15000
            val input = BufferedInputStream(s.getInputStream())
            val out = s.getOutputStream()
            val request = runCatching { readRequest(input) }.getOrNull()
            if (request == null) return respond(out, 400, error("Bad request"))
            requests++
            if (!authorized(request.headers["authorization"])) return respond(out, 401, error("Missing or wrong token"))
            when {
                request.method == "GET" && request.path == "/v1/health" ->
                    respond(out, 200, page("(function(){return {ok:true,app:'opensro-mobile',bot:!!(window.SROLean&&window.SROLean.brain)};})()") ?: JSONObject().put("ok", true).put("app", "opensro-mobile").put("bot", false).toString())
                request.method == "GET" && request.path == "/v1/state" -> {
                    val since = request.query["since"]?.toLongOrNull()?.coerceAtLeast(0) ?: 0
                    val result = page(botCall("state($since)"))
                    respond(out, if (result != null) 200 else 504, result ?: error("The game page did not answer"))
                }
                request.method == "POST" && request.path == "/v1/act" -> {
                    val body = runCatching { JSONObject(request.body) }.getOrNull()
                        ?: return respond(out, 400, error("Body must be JSON {action, args}"))
                    val action = body.optString("action")
                    if (!ACTION.matches(action)) return respond(out, 400, error("Bad action name"))
                    val args = body.optJSONObject("args") ?: JSONObject()
                    // The args travel as a quoted JSON string and are parsed inside the page: no code from the request runs.
                    val result = page(botCall("act(${JSONObject.quote(action)},JSON.parse(${JSONObject.quote(args.toString())}))"))
                    respond(out, if (result != null) 200 else 504, result ?: error("The game page did not answer"))
                }
                else -> respond(out, 404, error("Unknown endpoint"))
            }
        }
    }

    private fun botCall(call: String): String =
        "(function(){try{var b=window.SROLean&&window.SROLean.brain;if(!b)return {ok:false,message:'Open the game with NIX Bot enabled first.'};return b.$call;}catch(e){return {ok:false,message:String(e)};}})()"

    /** Runs a script in the page on the main thread and waits for its JSON result. */
    private fun page(script: String): String? {
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>(null)
        main.post { try { evaluate(script) { raw -> result.set(raw); latch.countDown() } } catch (t: Throwable) { latch.countDown() } }
        if (!latch.await(8, TimeUnit.SECONDS)) return null
        val raw = result.get()?.trim()
        return if (raw.isNullOrEmpty() || raw == "null" || raw == "undefined") null else raw
    }

    private fun authorized(header: String?): Boolean {
        val expected = token
        if (expected.isEmpty() || header == null || !header.startsWith("Bearer ")) return false
        return MessageDigest.isEqual(header.removePrefix("Bearer ").trim().toByteArray(), expected.toByteArray())
    }

    private data class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String)

    private fun readRequest(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > 16 * 1024) return null
        }
        val lines = head.toString(Charsets.UTF_8.name()).split("\r\n").filter { it.isNotEmpty() }
        val parts = lines.firstOrNull()?.split(" ") ?: return null
        if (parts.size < 2) return null
        val headers = lines.drop(1).mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
        }.toMap()
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length < 0 || length > MAX_BODY) return null
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) return null
            read += n
        }
        return Request(parts[0].uppercase(), path, query, headers, String(body, Charsets.UTF_8))
    }

    private fun respond(out: OutputStream, code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; else -> "Gateway Timeout" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun error(message: String) = JSONObject().put("ok", false).put("message", message).toString()

    companion object {
        const val DEFAULT_PORT = 8765
        private const val MAX_BODY = 64 * 1024
        private val ACTION = Regex("^[a-z_]{1,32}$")

        fun newToken(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        }

        /** This phone's LAN addresses, for pairing a brain on a PC. */
        fun lanAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is java.net.Inet4Address && !it.isLoopbackAddress }
                .mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
    }
}

/** The bot profile's LLM switches, as SROLean.brain.config() reports them. */
data class BrainBotConfig(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val hands: Boolean = false,
    val chat: Boolean = false,
    val goal: String = "",
) {
    companion object {
        fun parse(raw: String?): BrainBotConfig? {
            val text = raw?.trim() ?: return null
            if (!text.startsWith("{")) return null
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
            return BrainBotConfig(true, o.optBoolean("enabled"), o.optBoolean("hands"), o.optBoolean("chat"), o.optString("goal"))
        }
    }
}
