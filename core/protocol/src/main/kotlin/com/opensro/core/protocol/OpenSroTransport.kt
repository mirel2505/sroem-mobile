package com.opensro.core.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class OpenSroTransport(
    private val httpClient: OkHttpClient,
    private val authClient: OpenSroAuthClient,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        _events.tryEmit(
            ProtocolEvent.Warning("Transport coroutine error: ${t.message ?: t::class.simpleName}"),
        )
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val _events = MutableSharedFlow<ProtocolEvent>(extraBufferCapacity = 512)
    val events: Flow<ProtocolEvent> = _events.asSharedFlow()

    private val registry = WorldReferenceRegistry()
    private val objectList = ObjectListAssembler(registry)

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var activeSession: LoginSession? = null

    @Volatile
    private var activeCharacter: String = ""

    @Volatile
    private var cacheDirectory: File? = null

    @Volatile
    private var resumeToken: ByteArray = ByteArray(0)

    @Volatile
    private var phase: TransportPhase = TransportPhase.DISCONNECTED

    @Volatile
    private var worldBound = false

    @Volatile
    private var gameReadySent = false

    private val streamPosition = AtomicLong(0L)
    private var lastAckedPosition = 0L
    private var lastPingSentAtMs = 0L
    private val connectionEpoch = AtomicInteger(0)
    private val manualDisconnect = AtomicBoolean(false)

    private var inboundChannel: Channel<ByteArray>? = null
    private var connectJob: Job? = null
    private var actorJob: Job? = null
    private var heartbeatJob: Job? = null

    fun connect(
        session: LoginSession,
        characterName: String,
        cacheDir: File? = null,
    ) {
        val epoch = connectionEpoch.incrementAndGet()
        manualDisconnect.set(false)
        closeSocketOnly()
        connectJob?.cancel()
        actorJob?.cancel()
        heartbeatJob?.cancel()
        inboundChannel?.close()

        activeSession = session
        activeCharacter = characterName
        cacheDirectory = cacheDir
        resumeToken = ByteArray(0)
        streamPosition.set(0L)
        lastAckedPosition = 0L
        worldBound = false
        gameReadySent = false
        objectList.reset()

        openConnection(epoch, isResume = false)
    }

    fun reconnect(): Boolean {
        val session = activeSession ?: return false
        if (activeCharacter.isBlank() || resumeToken.isEmpty()) return false
        val epoch = connectionEpoch.incrementAndGet()
        manualDisconnect.set(false)
        closeSocketOnly()
        connectJob?.cancel()
        actorJob?.cancel()
        heartbeatJob?.cancel()
        inboundChannel?.close()
        openConnection(epoch, isResume = true)
        return true
    }

    fun disconnectCleanly() {
        connectionEpoch.incrementAndGet()
        manualDisconnect.set(true)
        connectJob?.cancel()
        actorJob?.cancel()
        heartbeatJob?.cancel()
        inboundChannel?.close()
        inboundChannel = null
        val ws = webSocket
        webSocket = null
        if (ws != null) {
            runCatching { ws.send(TransportCodec.encodeFrame(TransportCodec.encodeBye(0)).toByteString()) }
            runCatching { ws.close(1000, "Client sign-out") }
        }
        resumeToken = ByteArray(0)
        worldBound = false
        gameReadySent = false
        objectList.reset()
        setPhase(TransportPhase.DISCONNECTED, "Disconnected")
    }

    fun sendFrame(opcode: Int, payload: ByteArray): Boolean {
        val ws = webSocket ?: return false
        return runCatching {
            val encoded = TransportCodec.encodeFrame(WireFrame(opcode, payload))
            ws.send(encoded.toByteString())
        }.getOrDefault(false)
    }

    fun shutdown() {
        disconnectCleanly()
        scope.cancel()
    }

    private fun openConnection(epoch: Int, isResume: Boolean) {
        val session = activeSession ?: return
        val channel = Channel<ByteArray>(Channel.UNLIMITED)
        inboundChannel = channel

        setPhase(
            if (isResume) TransportPhase.RECONNECTING else TransportPhase.CONNECTING_TRANSPORT,
            if (isResume) "Resuming session for $activeCharacter..." else "Minting transport ticket...",
        )

        // Single-consumer sequential actor preserves strict FIFO packet ordering even
        // while suspending on HTTP reference fetches or EnterWorld token minting.
        actorJob = scope.launch {
            for (rawBytes in channel) {
                if (!isActive || epoch != connectionEpoch.get()) break
                try {
                    handleBinaryMessage(epoch, rawBytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    if (epoch == connectionEpoch.get() && !manualDisconnect.get()) {
                        val msg = t.message ?: t::class.simpleName ?: "Protocol handling error"
                        setPhase(TransportPhase.DISCONNECTED, msg)
                        _events.tryEmit(
                            ProtocolEvent.Disconnected(
                                reason = "Protocol error: $msg",
                                canResume = resumeToken.isNotEmpty() && worldBound,
                            ),
                        )
                        closeSocketOnly()
                    }
                }
            }
        }

        connectJob = scope.launch {
            try {
                val admission = authClient.mintTransportToken(session)
                if (epoch != connectionEpoch.get() || !isActive) return@launch

                val (_, wsEndpoint) = OpenSroAuthClient.normalizeTransportEndpoints(session.transportUrl)
                val wsRequest = Request.Builder().url(wsEndpoint).build()
                val helloFrame = TransportCodec.encodeFrame(
                    TransportCodec.encodeHello(
                        admissionToken = admission,
                        resumeToken = if (isResume) resumeToken else ByteArray(0),
                        lastAppliedPosition = streamPosition.get(),
                    ),
                )

                val listener = object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        if (epoch != connectionEpoch.get()) {
                            webSocket.close(1000, "Superseded")
                            return
                        }
                        webSocket.send(helloFrame.toByteString())
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        if (epoch != connectionEpoch.get()) return
                        channel.trySend(bytes.toByteArray())
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (epoch != connectionEpoch.get()) return
                        channel.close()
                        heartbeatJob?.cancel()
                        if (!manualDisconnect.get()) {
                            setPhase(TransportPhase.DISCONNECTED, "Closed ($code): $reason")
                            _events.tryEmit(
                                ProtocolEvent.Disconnected(
                                    reason = if (reason.isNotBlank()) "Closed ($code): $reason" else "Connection closed ($code)",
                                    canResume = resumeToken.isNotEmpty() && worldBound,
                                ),
                            )
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (epoch != connectionEpoch.get()) return
                        channel.close()
                        heartbeatJob?.cancel()
                        if (!manualDisconnect.get()) {
                            val msg = t.message ?: "WebSocket connection failed"
                            setPhase(TransportPhase.DISCONNECTED, msg)
                            _events.tryEmit(
                                ProtocolEvent.Disconnected(
                                    reason = msg,
                                    canResume = resumeToken.isNotEmpty() && worldBound,
                                ),
                            )
                        }
                    }
                }

                webSocket = httpClient.newWebSocket(wsRequest, listener)
            } catch (t: Throwable) {
                channel.close()
                if (epoch == connectionEpoch.get() && !manualDisconnect.get()) {
                    val msg = t.message ?: "Connection failed"
                    setPhase(TransportPhase.DISCONNECTED, msg)
                    _events.tryEmit(
                        ProtocolEvent.Disconnected(
                            reason = msg,
                            canResume = resumeToken.isNotEmpty() && worldBound,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun handleBinaryMessage(epoch: Int, bytes: ByteArray) {
        val frame = try {
            TransportCodec.decodeFrame(bytes)
        } catch (t: Throwable) {
            _events.tryEmit(ProtocolEvent.Warning("Malformed frame (${bytes.size}B): ${t.message}"))
            return
        }

        if (frame.opcode > Opcodes.MAX_RESERVED_OPCODE) {
            val pos = streamPosition.incrementAndGet()
            _events.tryEmit(ProtocolEvent.FrameObserved(frame.opcode, bytes.size, pos))
            if (bytes.size >= ProtocolConstants.STREAM_ACK_LARGE_FRAME_BYTES) {
                sendStreamAckNow(pos)
            }
        } else {
            _events.tryEmit(ProtocolEvent.FrameObserved(frame.opcode, bytes.size, streamPosition.get()))
        }

        when (frame.opcode) {
            Opcodes.OP_WELCOME -> handleWelcome(epoch, frame.payload)
            Opcodes.OP_PING -> sendFrame(Opcodes.OP_PONG, frame.payload)
            Opcodes.OP_PONG -> {
                if (lastPingSentAtMs > 0L) {
                    val rtt = (System.currentTimeMillis() - lastPingSentAtMs).coerceAtLeast(0L)
                    _events.tryEmit(ProtocolEvent.PingMeasured(rtt))
                }
            }
            Opcodes.OP_ENTER_WORLD_RESULT -> handleEnterWorldResult(epoch, frame.payload)
            Opcodes.SHOP_CATALOG_CONTROL -> {
                runCatching {
                    WorldPacketDecoders.decodeShopCatalogControl(frame.payload)
                }.getOrNull()?.let { _events.tryEmit(it) }
            }
            Opcodes.SHOP_INVENTORY_CONTROL -> {
                runCatching {
                    WorldPacketDecoders.decodeShopInventoryControl(frame.payload, registry)
                }.getOrNull()?.let { _events.tryEmit(it) }
            }
            Opcodes.OP_STRUCTURED_SIDECAR,
            Opcodes.OP_PREDICTED_MOVE_RESULT,
            -> Unit
            else -> handleWorldFrame(frame)
        }
    }

    private suspend fun handleWelcome(epoch: Int, payload: ByteArray) {
        val welcome = TransportCodec.decodeWelcome(payload)
        resumeToken = welcome.resumeToken
        sendFrame(Opcodes.OP_TRANSPORT_REPORT, TransportCodec.encodeTransportReport(0).payload)
        startHeartbeat(epoch)

        setPhase(TransportPhase.ENTERING_WORLD, "Entering world as $activeCharacter...")
        try {
            val session = activeSession ?: return
            val token = authClient.mintEnterWorldToken(session, activeCharacter)
            if (epoch != connectionEpoch.get()) return
            val enterFrame = TransportCodec.encodeEnterWorld(
                division = session.divisionId,
                character = activeCharacter,
                admissionToken = token,
            )
            sendFrame(enterFrame.opcode, enterFrame.payload)
        } catch (t: Throwable) {
            if (epoch == connectionEpoch.get()) {
                _events.tryEmit(
                    ProtocolEvent.Disconnected(
                        reason = t.message ?: "EnterWorld admission rejected",
                        canResume = false,
                    ),
                )
                closeSocketOnly()
            }
        }
    }

    private suspend fun handleEnterWorldResult(epoch: Int, payload: ByteArray) {
        when (val result = TransportCodec.decodeEnterWorldResult(payload)) {
            is EnterWorldResult.Rejected -> {
                _events.tryEmit(
                    ProtocolEvent.Disconnected(
                        reason = "Server rejected world entry (code 0x${result.nativeErrorCode.toString(16)})",
                        canResume = false,
                    ),
                )
                closeSocketOnly()
            }
            is EnterWorldResult.Accepted -> {
                val wrapper = try {
                    WorldPacketDecoders.parseEnterWorldWrapper(result.jsonText)
                } catch (t: Throwable) {
                    if (epoch == connectionEpoch.get()) {
                        _events.tryEmit(
                            ProtocolEvent.Disconnected(
                                reason = "Invalid EnterWorld payload: ${t.message}",
                                canResume = false,
                            ),
                        )
                        closeSocketOnly()
                    }
                    return
                }
                val bootstrapDto = wrapper.bootstrap ?: run {
                    if (epoch == connectionEpoch.get()) {
                        _events.tryEmit(
                            ProtocolEvent.Disconnected(
                                reason = "EnterWorld JSON missing bootstrap",
                                canResume = false,
                            ),
                        )
                        closeSocketOnly()
                    }
                    return
                }

                if (wrapper.v == 2 && wrapper.references != null) {
                    setPhase(TransportPhase.LOADING_REFERENCES, "Downloading world references...")
                    val session = activeSession ?: return
                    try {
                        val refsJson = authClient.fetchReferencesJson(
                            transportUrl = session.transportUrl,
                            descriptor = wrapper.references,
                            cacheDir = cacheDirectory,
                        )
                        if (epoch != connectionEpoch.get()) return
                        val externalRefs = WorldPacketDecoders.parseWorldReferences(refsJson)
                        applyBootstrap(bootstrapDto, externalRefs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        if (epoch == connectionEpoch.get()) {
                            _events.tryEmit(
                                ProtocolEvent.Disconnected(
                                    reason = "References load failed: ${t.message}",
                                    canResume = false,
                                ),
                            )
                            closeSocketOnly()
                        }
                    }
                } else {
                    try {
                        applyBootstrap(bootstrapDto, null)
                    } catch (t: Throwable) {
                        if (epoch == connectionEpoch.get()) {
                            _events.tryEmit(
                                ProtocolEvent.Disconnected(
                                    reason = "Bootstrap decode failed: ${t.message}",
                                    canResume = false,
                                ),
                            )
                            closeSocketOnly()
                        }
                    }
                }
            }
        }
    }

    private fun applyBootstrap(dto: EnterWorldBootstrapDto, externalRefs: WorldReferencesDto?) {
        registry.installFrom(dto.refObjSnapshot, dto.refItemSnapshot, dto.refSkillSnapshot, externalRefs)
        val decoded = WorldPacketDecoders.buildBootstrap(dto, registry)
        worldBound = true
        gameReadySent = false
        setPhase(TransportPhase.LOADING_WORLD, "Synchronizing visible objects...")
        _events.tryEmit(ProtocolEvent.BootstrapLoaded(decoded))
    }

    private fun handleWorldFrame(frame: WireFrame) {
        try {
            when (frame.opcode) {
                Opcodes.RESET_CLIENT -> {
                    objectList.reset()
                    gameReadySent = false
                    sendFrame(Opcodes.RESET_CLIENT_ACK, ByteArray(0))
                    setPhase(TransportPhase.LOADING_WORLD, "Resetting region state...")
                    _events.tryEmit(ProtocolEvent.WorldReset(keepPlayer = true))
                }
                Opcodes.RESET_REGION -> {
                    objectList.reset()
                    gameReadySent = false
                    setPhase(TransportPhase.LOADING_WORLD, "Crossing region...")
                    _events.tryEmit(ProtocolEvent.WorldReset(keepPlayer = true))
                }
                Opcodes.SERVER_CLOCK_GID_LATCH -> {
                    val (gid, clock) = WorldPacketDecoders.decodeLocalLatch(frame.payload)
                    _events.tryEmit(ProtocolEvent.LocalLatched(gid, clock))
                }
                Opcodes.OBJECT_LIST_START -> objectList.start(frame.payload)
                Opcodes.OBJECT_LIST_CHUNK -> objectList.chunk(frame.payload)
                Opcodes.OBJECT_LIST_FINALIZE -> {
                    val (spawns, despawns, warnings) = objectList.finalizeList()
                    warnings.forEach { _events.tryEmit(ProtocolEvent.Warning(it)) }
                    _events.tryEmit(ProtocolEvent.EntitiesBatch(spawns, despawns))
                    if (!gameReadySent) {
                        sendFrame(Opcodes.GAME_READY, ByteArray(0))
                        gameReadySent = true
                        setPhase(TransportPhase.IN_WORLD, "Connected • $activeCharacter")
                    }
                }
                Opcodes.SINGLE_OBJECT_SPAWN -> {
                    val entity = WorldPacketDecoders.decodeSpawn(frame.payload, appear = true, registry = registry)
                    if (entity != null) {
                        _events.tryEmit(ProtocolEvent.EntitySpawned(entity))
                    }
                }
                Opcodes.OBJECT_DESPAWN -> {
                    val gid = WorldPacketDecoders.decodeDespawn(frame.payload)
                    _events.tryEmit(ProtocolEvent.EntityDespawned(gid))
                }
                Opcodes.VITALS_UPDATE -> {
                    _events.tryEmit(ProtocolEvent.VitalsChanged(WorldPacketDecoders.decodeVitals(frame.payload)))
                }
                Opcodes.OBJECT_STATE_REFRESH -> {
                    val (gid, ch, value) = WorldPacketDecoders.decodeStateRefresh(frame.payload)
                    _events.tryEmit(ProtocolEvent.StateRefreshed(gid, ch, value))
                }
                Opcodes.MOVEMENT_ACK -> {
                    _events.tryEmit(ProtocolEvent.MovementUpdated(WorldPacketDecoders.decodeNativeMovement(frame.payload)))
                }
                Opcodes.OBJECT_SOURCE_MOVE,
                Opcodes.OBJECT_SOURCE_CORRECTION,
                -> {
                    _events.tryEmit(WorldPacketDecoders.decodePositionUpdate(frame.opcode, frame.payload))
                }
                Opcodes.MOVEMENT_SPEED -> {
                    val (gid, walk, run) = WorldPacketDecoders.decodeMovementSpeeds(frame.payload)
                    _events.tryEmit(ProtocolEvent.SpeedUpdated(gid, walk, run))
                }
                Opcodes.POINTS_UPDATE -> {
                    WorldPacketDecoders.decodePointsUpdate(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.LEVEL_UP_EFFECT -> {
                    if (frame.payload.size == 4) {
                        val gid = BinaryReader(frame.payload).readU32()
                        _events.tryEmit(ProtocolEvent.LevelUp(gid))
                    }
                }
                Opcodes.CHAT_BROADCAST -> {
                    WorldPacketDecoders.decodeChatBroadcast(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.ITEM_USE_RESPONSE -> {
                    WorldPacketDecoders.decodeItemUseResponse(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.ITEM_MOVE_RESPONSE -> {
                    WorldPacketDecoders.decodeItemMoveResponse(frame.payload, registry).forEach { _events.tryEmit(it) }
                }
                Opcodes.DURABILITY_UPDATE -> {
                    WorldPacketDecoders.decodeDurabilityUpdate(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.AMMO_UPDATE -> {
                    WorldPacketDecoders.decodeAmmoUpdate(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.OBJECT_SELECT_RESULT -> {
                    WorldPacketDecoders.decodeTargetSelectResult(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.SKILL_CAST_RESULT -> {
                    WorldPacketDecoders.decodeSkillCastResult(frame.payload)?.let { _events.tryEmit(it) }
                }
                Opcodes.COS_RECORD_CREATE -> {
                    WorldPacketDecoders.decodeCosRecordCreate(frame.payload, registry)?.let { _events.tryEmit(it) }
                }
                Opcodes.STORAGE_LIST -> {
                    WorldPacketDecoders.decodeStorageList(frame.payload, registry)?.let { _events.tryEmit(it) }
                }
            }
        } catch (t: Throwable) {
            _events.tryEmit(
                ProtocolEvent.Warning(
                    "Frame 0x${frame.opcode.toString(16)} (${frame.payload.size}B): ${t.message}",
                ),
            )
        }
    }

    private fun startHeartbeat(epoch: Int) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            var tick = 0
            while (isActive && epoch == connectionEpoch.get()) {
                delay(ProtocolConstants.STREAM_ACK_INTERVAL_MS)
                try {
                    val pos = streamPosition.get()
                    if (pos > lastAckedPosition) {
                        sendStreamAckNow(pos)
                    }
                    tick++
                    if (tick % 5 == 0) {
                        lastPingSentAtMs = System.currentTimeMillis()
                        sendFrame(Opcodes.OP_PING, byteArrayOf(0x4F, 0x53, 0x52, 0x4F))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun sendStreamAckNow(pos: Long) {
        lastAckedPosition = pos
        val frame = TransportCodec.encodeStreamAck(pos)
        sendFrame(frame.opcode, frame.payload)
    }

    private fun closeSocketOnly() {
        val ws = webSocket
        webSocket = null
        if (ws != null) {
            runCatching { ws.close(1000, "Reset") }
        }
    }

    private fun setPhase(next: TransportPhase, detail: String) {
        phase = next
        _events.tryEmit(ProtocolEvent.PhaseChanged(next, detail))
    }
}
