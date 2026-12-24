package com.opensro.core.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class ProtocolOutdatedException(
    val clientProtocol: Int,
    val serverProtocol: Int?,
) : IOException(
    if (serverProtocol != null) {
        "Server requires OpenSRO protocol v$serverProtocol (app speaks v$clientProtocol)."
    } else {
        "Server requires a newer OpenSRO protocol (app speaks v$clientProtocol)."
    },
)

class ApiRequestException(
    val statusCode: Int,
    val errorCode: String?,
    message: String,
) : IOException(message)

class OpenSroAuthClient(
    private val httpClient: OkHttpClient,
    val protocolVersion: Int = ProtocolConstants.PROTOCOL_VERSION,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun fetchServers(apiBase: String = ProtocolConstants.DEFAULT_API_BASE): List<ServerRecord> =
        withContext(Dispatchers.IO) {
            val base = normalizeApiBase(apiBase)
            val request = Request.Builder()
                .url("$base/title/servers")
                .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
                .header("Cache-Control", "no-store")
                .get()
                .build()
            val body = executeForText(request, 1 shl 20)
            json.decodeFromString<List<ServerRecord>>(body)
        }

    suspend fun login(
        apiBase: String = ProtocolConstants.DEFAULT_API_BASE,
        id: String,
        password: String,
        serverId: String,
        divisionId: String? = null,
    ): LoginSession = withContext(Dispatchers.IO) {
        val base = normalizeApiBase(apiBase)
        val payload = json.encodeToString(LoginRequest(id = id, password = password, serverId = serverId, divisionId = divisionId))
        val request = Request.Builder()
            .url("$base/title/login")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = executeForText(request, 65_536)
        val dto = json.decodeFromString<LoginResponseDto>(body)
        if (!dto.ok) {
            val extra = listOfNotNull(dto.blockReason, dto.blockEnd).joinToString(" • ").takeIf { it.isNotBlank() }
            val msg = listOfNotNull(dto.message ?: dto.code ?: "Authentication failed", extra).joinToString(" — ")
            throw ApiRequestException(200, dto.code, msg)
        }
        val token = dto.sessionToken?.takeIf { it.isNotBlank() }
            ?: throw ApiRequestException(200, "INVALID_RESPONSE", "Missing session token from login response")
        val resolvedDivision = dto.divisionId?.takeIf { it.isNotBlank() } ?: serverId
        val rawTransportUrl = dto.transportUrl?.takeIf { it.isNotBlank() }
            ?: throw ApiRequestException(200, "INVALID_RESPONSE", "Missing transportUrl from login response")
        val resolvedTransportUrl = resolveTransportBase(rawTransportUrl, base)
        LoginSession(
            apiBase = base,
            sessionToken = token,
            divisionId = resolvedDivision,
            transportUrl = resolvedTransportUrl,
            edgeRoute = dto.transportRoute ?: false,
            nativeServerName = dto.nativeServerName,
        )
    }

    suspend fun fetchRoster(session: LoginSession): List<CharacterSummary> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${session.apiBase}/character/list")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .header("Authorization", "Bearer ${session.sessionToken}")
            .get()
            .build()
        val body = executeForText(request, 1 shl 20)
        val dto = json.decodeFromString<CharacterRosterResponseDto>(body)
        if (dto.characterRosterContractVersion != 2 || dto.nativeResult != 1) {
            throw ApiRequestException(200, "ROSTER_UNSUPPORTED", "Unsupported character roster response")
        }
        dto.characters
    }

    suspend fun mintTransportToken(session: LoginSession): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${session.apiBase}/auth/transport-token")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .header("Authorization", "Bearer ${session.sessionToken}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = executeForText(request, 65_536)
        val dto = json.decodeFromString<MintTokenResponseDto>(body)
        if (!dto.ok || dto.token.isNullOrBlank()) {
            throw ApiRequestException(200, dto.code, dto.code ?: dto.message ?: "Transport admission rejected")
        }
        dto.token
    }

    suspend fun mintEnterWorldToken(
        session: LoginSession,
        characterName: String,
    ): String = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(
            EnterWorldTokenRequest(characterName = characterName, divisionId = session.divisionId),
        )
        val request = Request.Builder()
            .url("${session.apiBase}/auth/enterworld-token")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .header("Authorization", "Bearer ${session.sessionToken}")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val body = executeForText(request, 65_536)
        val dto = json.decodeFromString<MintTokenResponseDto>(body)
        if (!dto.ok || dto.token.isNullOrBlank()) {
            throw ApiRequestException(200, dto.code, dto.code ?: dto.message ?: "EnterWorld admission rejected")
        }
        dto.token
    }

    suspend fun fetchReferencesJson(
        transportUrl: String,
        descriptor: ReferencesDescriptor,
        cacheDir: File?,
    ): String = withContext(Dispatchers.IO) {
        require(Regex("^[a-f0-9]{64}$").matches(descriptor.sha256)) { "Invalid reference sha256" }
        require(descriptor.path == "/transport/references/${descriptor.sha256}.json") {
            "Unexpected reference path: ${descriptor.path}"
        }
        val cachedFile = cacheDir?.let { File(it, "${descriptor.sha256}.json") }
        if (cachedFile != null && cachedFile.isFile) {
            val bytes = cachedFile.readBytes()
            if (bytes.size == descriptor.bytes && sha256Hex(bytes) == descriptor.sha256) {
                return@withContext String(bytes, Charsets.UTF_8)
            }
            cachedFile.delete()
        }

        val (httpBase, _) = normalizeTransportEndpoints(transportUrl)
        val request = Request.Builder()
            .url("$httpBase${descriptor.path}")
            .header("Cache-Control", "no-transform")
            .get()
            .build()
        val bytes = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ApiRequestException(resp.code, null, "References unavailable (HTTP ${resp.code})")
            }
            val raw = resp.body?.bytes() ?: throw IOException("Empty references response")
            if (raw.size != descriptor.bytes) {
                throw IOException("References size mismatch: expected=${descriptor.bytes} actual=${raw.size}")
            }
            val digest = sha256Hex(raw)
            if (digest != descriptor.sha256) {
                throw IOException("References sha256 mismatch: expected=${descriptor.sha256} actual=$digest")
            }
            raw
        }
        if (cachedFile != null) {
            cachedFile.parentFile?.mkdirs()
            cachedFile.writeBytes(bytes)
        }
        String(bytes, Charsets.UTF_8)
    }

    suspend fun returnToCharacterSelect(session: LoginSession) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${session.apiBase}/title/character-select")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .header("Authorization", "Bearer ${session.sessionToken}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        runCatching {
            httpClient.newCall(request).execute().close()
        }
    }

    suspend fun logout(session: LoginSession) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${session.apiBase}/title/logout")
            .header(ProtocolConstants.PROTOCOL_HEADER, protocolVersion.toString())
            .header("Authorization", "Bearer ${session.sessionToken}")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        runCatching {
            httpClient.newCall(request).execute().close()
        }
    }

    private fun executeForText(request: Request, maxBytes: Int): String {
        httpClient.newCall(request).execute().use { resp ->
            val raw = resp.body?.bytes() ?: ByteArray(0)
            if (raw.size > maxBytes) {
                throw IOException("HTTP response exceeded max bytes ($maxBytes)")
            }
            val text = String(raw, Charsets.UTF_8)
            if (resp.code == 426) {
                val outdated = runCatching { json.decodeFromString<OutdatedProtocolDto>(text) }.getOrNull()
                throw ProtocolOutdatedException(protocolVersion, outdated?.protocol)
            }
            if (!resp.isSuccessful) {
                val parsed = runCatching { json.decodeFromString<LoginResponseDto>(text) }.getOrNull()
                val msg = parsed?.message ?: parsed?.code ?: text.take(200).ifBlank { "HTTP ${resp.code}" }
                throw ApiRequestException(resp.code, parsed?.code, msg)
            }
            return text
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeApiBase(apiBase: String): String {
            val trimmed = apiBase.trim().removeSuffix("/")
            return trimmed
        }

        fun resolveTransportBase(advertisedUrl: String, fallbackApiBase: String? = null): String {
            val trimmed = advertisedUrl.trim()
            return if (trimmed.startsWith("/")) {
                val baseHttp = (fallbackApiBase ?: ProtocolConstants.DEFAULT_API_BASE).trim().toHttpUrl()
                baseHttp.resolve(trimmed)?.toString()
                    ?: throw IllegalArgumentException("Invalid relative transportUrl: $advertisedUrl")
            } else {
                trimmed
            }
        }

        fun normalizeTransportEndpoints(
            advertisedUrl: String,
            fallbackApiBase: String? = null,
        ): Pair<String, String> {
            val parsed = resolveTransportBase(advertisedUrl, fallbackApiBase).toHttpUrl()
            val path = parsed.encodedPath.removeSuffix("/")
            val basePath = if (path.endsWith("/transport/ws")) {
                path.removeSuffix("/transport/ws")
            } else {
                path
            }
            val httpUrl = parsed.newBuilder()
                .encodedPath(if (basePath.isEmpty()) "/" else basePath)
                .query(null)
                .fragment(null)
                .build()
            val httpBase = httpUrl.toString().removeSuffix("/")
            val wsScheme = if (parsed.scheme.equals("https", ignoreCase = true)) "wss" else "ws"
            val portPart = if ((parsed.scheme == "https" && parsed.port == 443) ||
                (parsed.scheme == "http" && parsed.port == 80)
            ) {
                ""
            } else {
                ":${parsed.port}"
            }
            val wsEndpoint = "$wsScheme://${parsed.host}$portPart$basePath/transport/ws"
            return httpBase to wsEndpoint
        }

        fun createDefaultHttpClient(): OkHttpClient {
            val cookieStore = InMemoryCookieJar()
            return OkHttpClient.Builder()
                .cookieJar(cookieStore)
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build()
        }

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val existing = store.computeIfAbsent(url.host) { mutableListOf() }
        synchronized(existing) {
            for (cookie in cookies) {
                existing.removeAll { it.name == cookie.name && it.path == cookie.path }
                if (cookie.expiresAt > System.currentTimeMillis()) {
                    existing.add(cookie)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val list = store[url.host] ?: return emptyList()
        val now = System.currentTimeMillis()
        synchronized(list) {
            list.removeAll { it.expiresAt <= now }
            return list.filter { it.matches(url) }
        }
    }
}
