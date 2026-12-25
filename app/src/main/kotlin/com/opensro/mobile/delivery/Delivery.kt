package com.opensro.mobile.delivery

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.*
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val MANIFEST = "/assets/packs/manifest.json"
private const val ORDER = "/assets/delivery/background-install.json"

private fun origin(url: String): String {
    val uri = URI(url)
    require(uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null)
    return "https://" + uri.rawAuthority.lowercase()
}

private fun fetch(url: String, start: Long = 0, end: Long = 0, total: Long = 0): InputStream {
    val c = URL(url).openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.connectTimeout = 10000
        c.readTimeout = 25000
        if (total > 0) c.setRequestProperty("Accept-Encoding", "identity")
        val partial = start != 0L || end != total
        if (partial) c.setRequestProperty("Range","bytes=$start-${end-1}")
        if (partial) {
            if (c.responseCode != 206 || c.getHeaderField("Content-Range") != "bytes $start-${end-1}/$total")
                throw IOException("Unusable range")
        } else if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        if (total > 0 && c.contentLengthLong >= 0 && c.contentLengthLong != end-start) throw IOException()
        return object : FilterInputStream(c.inputStream) {
            override fun close() { try { super.close() } finally { c.disconnect() } }
        }
    } catch (e: Exception) { c.disconnect(); throw e }
}

private class LocalAssets(val server: String, val index: Index, private val store: PackStore) {
    private val archives = java.util.concurrent.ConcurrentHashMap<String, VerifiedArchive>()

    fun publish(pack: Pack) {
        if (pack.hash in store.verified)
            archives[pack.path] = VerifiedArchive(store.archive(pack), pack.bytes)
    }

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        if (request.method != "GET" || request.isForMainFrame) return null
        val uri = request.url
        if (uri.scheme != "https" || uri.encodedAuthority?.lowercase() != server.removePrefix("https://")) return null
        val path = uri.path ?: return null
        if (!path.startsWith("/assets/") && !path.startsWith("/hd/")) return null
        val entry = index.byPath[path.lowercase()]
        val archive = archives[entry?.pack?.path ?: path] ?: return null
        val member = entry?.file
        val size = member?.length ?: index.packs.firstOrNull { it.path == path }?.bytes ?: return null
        val range = request.requestHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
        val span = byteRange(range,size) ?: return null
        val headers = mutableMapOf("Accept-Ranges" to "bytes",
            "Cache-Control" to "no-store", "Cross-Origin-Resource-Policy" to "same-origin")
        if (range != null) headers["Content-Range"] = "bytes ${span.first}-${span.last}/$size"
        val stream = if (member == null) (archive.open() ?: return null) else {
            // Validate direct responses before handing them to the WebView.
            if (member.length > 32L*1024*1024) return null
            val data = ByteArray(member.length.toInt())
            (archive.open() ?: return null).use { file ->
                file.channel.position(requireNotNull(entry).pack.header + member.offset)
                val raw = Limited(file, member.stored)
                DataInputStream(member.decode(raw)).use { input ->
                    input.readFully(data)
                    if (input.read() != -1) return null
                }
            }
            if (!data.inputStream().matches(member.length,member.hash,ByteArray(8192))) return null
            ByteArrayInputStream(data)
        }
        return WebResourceResponse(member?.mime ?: "application/octet-stream", null,
            if (range == null) 200 else 206, if (range == null) "OK" else "Partial Content", headers, webViewBody(stream, span))
    }
}

internal data class Progress(val count: Int = 0, val files: Int = 0, val done: Long = 0,
    val transfer: Long = 0, val full: Long = 0, val decoded: Long = 0,
    val consent: Boolean = false, val ready: Boolean = false, val status: String = "Verificăm datele jocului…")

private class ConsentNeeded : Exception()

internal class GameDelivery(private val app: Application) : AndroidViewModel(app) {
    var progress by mutableStateOf<Progress?>(Progress())
        private set
    @Volatile private var local: LocalAssets? = null
    private val prefs = app.getSharedPreferences("game_delivery", 0)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private var consent = CompletableDeferred<Unit>()
    private var job: Job? = null
    private var initialized = false
    var accepted by mutableStateOf(prefs.getInt("terms", 0) == TERMS_VERSION)
        private set
    var downloadMode by mutableStateOf(if (prefs.contains("download")) prefs.getBoolean("download",false) else null)
        private set
    var playing by mutableStateOf(false)
        private set

    fun agree() {
        prefs.edit().putInt("terms", TERMS_VERSION).apply()
        accepted = true
    }

    fun accept() { consent.complete(Unit) }

    fun playEarly() {
        if (progress?.ready == true && progress?.consent == false) playing = true
    }

    fun start(url: String) {
        if (initialized || !accepted) return
        downloadMode?.let { select(it,url) }
    }

    fun select(download: Boolean, url: String) {
        if (!accepted) return
        initialized = true
        prefs.edit().putBoolean("download",download).apply()
        downloadMode = download
        val previous = job
        previous?.cancel()
        if (!download) {
            local = null
            progress = null
            playing = true
            return
        }
        progress = Progress()
        job = viewModelScope.launch {
            previous?.join()
            consent = CompletableDeferred()
            try {
                withContext(Dispatchers.IO) { sync(origin(url)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Leave the normal network WebView available on any sync failure.
            } finally {
                if (isActive) {
                    progress = null
                    playing = true
                }
            }
        }
    }

    fun intercept(request: WebResourceRequest): WebResourceResponse? =
        try { if (downloadMode == true) local?.intercept(request) else null } catch (_: Exception) { null }

    private fun restricted(): Boolean {
        if (consent.isCompleted) return false
        val cm = network ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: throw IOException("Offline")
        return cm.isActiveNetworkMetered || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    private suspend fun sync(server: String) {
        val ctx = currentCoroutineContext()
        val dir = File(app.noBackupFilesDir,"game-packs")
        require(dir.isDirectory || dir.mkdirs())
        val order = runCatching {
            fetch(server+ORDER).use { Limited(it,12L*1024*1024).readBytes() }
        }.getOrNull()
        val index = fetch(server+MANIFEST).use { manifest ->
            parseIndex(Limited(manifest,48L*1024*1024).reader(),order?.inputStream()?.reader())
        }
        val store = PackStore(dir)
        val missing = index.packs.filterNot { ctx.ensureActive(); store.valid(it) }
        store.indexPrevious(missing.flatMap { it.files }.mapTo(hashSetOf()) { it.hash },index.packs)
        ctx.ensureActive()
        val assets = LocalAssets(server,index,store)
        index.packs.forEach(assets::publish)
        local = assets
        val plans = missing.map { store.plan(it) }
        var files = index.count - missing.sumOf { it.files.size }
        var total = plans.sumOf { it.remaining() }
        var done = 0L
        fun show(status: String = "Descărcăm datele jocului", ask: Boolean = false) {
            progress = Progress(files,index.count,done,total,index.total,index.decoded,ask,index.canPlay(store.verified),status)
        }
        try {
            packs@ for (initial in plans) {
                ctx.ensureActive()
                val pack = initial.pack
                var plan = initial
                var retries = 0
                val before = done
                var budget = plan.remaining()
                var last = 0L
                while (true) {
                    ctx.ensureActive()
                    if (plan.remaining() > 0 && restricted()) {
                        show("Date mobile sau rețea tarifată",true)
                        while (restricted()) withTimeoutOrNull(1500L) { consent.await() }
                    }
                    if (dir.usableSpace < pack.bytes - plan.partial.length() + 32L*1024*1024) break@packs
                    show()
                    try {
                        store.fill(plan, { from, until ->
                            ctx.ensureActive()
                            if (restricted()) throw ConsentNeeded()
                            fetch(server+pack.path,from,until,pack.bytes)
                        }) { pos ->
                            ctx.ensureActive()
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now-last > 200) {
                                last = now
                                done = before + budget - plan.remaining(pos)
                                show()
                                if (pos < pack.bytes && restricted()) throw ConsentNeeded()
                            }
                        }
                        if (store.commit(plan)) {
                            assets.publish(pack)
                            break
                        }
                        if (++retries > 2) throw IllegalStateException("Pack mismatch")
                        // A different gzip representation can have the same decoded digest.
                        plan = store.plan(pack,false)
                        total += plan.remaining()
                        budget += plan.remaining()
                    } catch (_: ConsentNeeded) {
                        continue
                    } catch (e: IOException) {
                        if (++retries > 3) throw e
                        show("Reluăm descărcarea…")
                        delay(1000L shl retries)
                    }
                }
                files += pack.files.size
                done = before + budget
                show()
            }
            store.prune(index)
        } finally {
            if (!ctx.isActive) local = null
        }
    }
}
