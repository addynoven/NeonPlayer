/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordGateway.kt
 * (ktor WebSocket replaced by OkHttp; opcodes, heartbeat, resume/identify and reconnect logic unchanged)
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import timber.log.Timber
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

sealed interface GatewayEvent {
    data object Ready : GatewayEvent
    data object Resumed : GatewayEvent
    data class Disconnected(val code: Int) : GatewayEvent
    data object RefreshToken : GatewayEvent
    data class Fatal(val code: Int) : GatewayEvent
}

class DiscordGateway(
    private val appId: String,
    private val tokenProvider: suspend () -> String,
    private val externalScope: CoroutineScope,
    httpClient: OkHttpClient,
    private val connectionAllowed: () -> Boolean = { true },
) {
    // A gateway socket is idle between heartbeats, so the default read timeout must not apply.
    private val client = httpClient.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()

    private val _events = MutableSharedFlow<GatewayEvent>(replay = 0, extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<GatewayEvent> = _events.asSharedFlow()

    @Volatile private var currentSeq: Int = 0
    @Volatile private var _sessionId: String? = null
    val sessionId: String? get() = _sessionId

    @Volatile private var socket: WebSocket? = null
    @Volatile private var isOpen: Boolean = false
    @Volatile private var gatewayUrl: String = DEFAULT_GATEWAY_URL
    @Volatile private var heartbeatJob: Job? = null
    @Volatile private var lastAckAtMs: Long = 0L

    private val reconnectBackoff = DiscordReconnectBackoff()
    private val generation = AtomicLong(0)

    // Frames are handled one at a time, in arrival order.
    private val frames = Channel<String>(Channel.UNLIMITED)

    init {
        externalScope.launch { for (frame in frames) handleFrame(frame) }
    }

    suspend fun connect(): Boolean {
        if (!connectionAllowed()) throw CancellationException("Discord gateway is disabled")
        val myGeneration = generation.incrementAndGet()
        heartbeatJob?.cancel()
        heartbeatJob = null
        val opened = CompletableDeferred<Unit>()
        val request = Request.Builder().url(gatewayUrl).header("User-Agent", DiscordSuperProperties.USER_AGENT).build()

        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation.get() != myGeneration || !connectionAllowed()) {
                    opened.completeExceptionally(CancellationException("Superseded Discord connection"))
                    webSocket.close(4000, "superseded")
                    return
                }
                isOpen = true
                lastAckAtMs = SystemClock.elapsedRealtime()
                opened.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (generation.get() != myGeneration) return
                frames.trySend(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                externalScope.launch { handleClose(code, myGeneration) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Timber.w(t, "Discord WebSocket failure")
                if (!opened.isCompleted) opened.completeExceptionally(t)
                externalScope.launch { handleClose(4000, myGeneration, force = true) }
            }
        })
        socket = ws

        return try {
            val connected = withTimeoutOrNull(15_000) { runCatching { opened.await() }.isSuccess } == true
            if (!connected) {
                ws.cancel()
                externalScope.launch { handleClose(4000, myGeneration, force = true) }
            }
            connected
        } catch (e: CancellationException) {
            ws.cancel()
            throw e
        }
    }

    fun close(code: Int = 1000, reason: String? = null) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (code == 1000) generation.incrementAndGet()
        val active = socket
        if (active == null) {
            isOpen = false
            return
        }
        runCatching { active.close(code.coerceIn(1000, 4999), reason) }
        if (code == 1000) {
            socket = null
            isOpen = false
        }
    }

    /** Closes the socket, sending [finalFrameJson] first when given (used to clear presence). */
    suspend fun suspendConnection(finalFrameJson: String? = null) {
        generation.incrementAndGet()
        heartbeatJob?.cancel()
        heartbeatJob = null
        val active = socket
        socket = null
        try {
            if (active != null && finalFrameJson != null && isOpen) runCatching { active.send(finalFrameJson) }
            active?.close(1000, null)
        } finally {
            isOpen = false
        }
    }

    fun sendAndAwait(frameJson: String): Boolean {
        val active = socket
        if (active == null || !isOpen || !connectionAllowed()) return false
        return runCatching { active.send(frameJson) }.getOrDefault(false)
    }

    fun identify(token: String) {
        val d = buildJsonObject {
            put("token", token)
            put("intents", 0)
            put("properties", buildJsonObject {
                put("os", DiscordSuperProperties.OS)
                put("browser", DiscordSuperProperties.BROWSER)
                put("device", appId)
            })
            put("compress", false)
        }
        sendAndAwait(wrapOp(OP_IDENTIFY, d))
    }

    private fun resume(sessionId: String, seq: Int, token: String) {
        sendAndAwait(wrapOp(OP_RESUME, buildJsonObject {
            put("token", token)
            put("session_id", sessionId)
            put("seq", seq)
        }))
    }

    private fun heartbeat(seq: Int) {
        val root = buildJsonObject {
            put("op", OP_HEARTBEAT)
            if (seq > 0) put("d", seq) else put("d", JsonNull)
        }
        sendAndAwait(root.toString())
    }

    private suspend fun handleFrame(text: String) {
        val json = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: Throwable) {
            Timber.w(e, "Discord frame was not JSON")
            return
        }
        val op = json["op"]?.jsonPrimitive?.int ?: -1
        val d = json["d"]
        val t = json["t"]?.jsonPrimitive?.contentOrNull
        val s = json["s"]?.jsonPrimitive?.intOrNull
        if (s != null && s > 0) currentSeq = s

        when (op) {
            OP_HELLO -> startHeartbeat(((d as? JsonObject)?.get("heartbeat_interval") as? JsonPrimitive)?.longOrNull ?: DEFAULT_HEARTBEAT_MS)
            OP_HEARTBEAT_ACK -> lastAckAtMs = SystemClock.elapsedRealtime()
            OP_DISPATCH -> when (t) {
                "READY" -> {
                    val data = d as? JsonObject ?: buildJsonObject {}
                    _sessionId = (data["session_id"] as? JsonPrimitive)?.content
                    (data["resume_gateway_url"] as? JsonPrimitive)?.contentOrNull?.let { gatewayUrl = discordResumeGatewayUrl(it) }
                    _events.emit(GatewayEvent.Ready)
                }
                "RESUMED" -> _events.emit(GatewayEvent.Resumed)
            }
            OP_INVALID_SESSION -> {
                val resumable = d?.jsonPrimitive?.booleanOrNull ?: false
                if (!resumable) resetForFreshIdentify()
                close(4000, "invalid session")
            }
            OP_HEARTBEAT -> heartbeat(currentSeq)
            OP_RECONNECT -> close(4000, "reconnect requested")
        }
    }

    private suspend fun handleClose(code: Int, closedGeneration: Long, force: Boolean = false) {
        if (generation.get() != closedGeneration) return
        if (!force && !isOpen && socket == null) return
        isOpen = false
        heartbeatJob?.cancel()
        heartbeatJob = null
        socket = null

        _events.emit(GatewayEvent.Disconnected(code))

        when (val action = DiscordReconnectStrategy.decide(code, _sessionId != null, currentSeq, _sessionId)) {
            is ReconnectAction.SurfaceFatal -> {
                resetForFreshIdentify()
                _events.emit(GatewayEvent.Fatal(code))
            }
            is ReconnectAction.RefreshAndReIdentify -> _events.emit(GatewayEvent.RefreshToken)
            is ReconnectAction.Resume, is ReconnectAction.ReIdentify -> {
                // A failed resume must start over on the initial URL with a new session.
                if (action is ReconnectAction.ReIdentify) forgetSession()
                delay(reconnectBackoff.nextDelayMs(rateLimited = code == 4008))
                if (generation.get() == closedGeneration && connectionAllowed()) performReconnect(action)
            }
        }
    }

    private suspend fun performReconnect(action: ReconnectAction) {
        try {
            if (!connect()) return
            val token = tokenProvider()
            when (action) {
                is ReconnectAction.Resume -> resume(action.sessionId, action.seq, token)
                is ReconnectAction.ReIdentify -> identify(token)
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.w(e, "Discord performReconnect failed")
        }
    }

    private fun startHeartbeat(intervalMs: Long) {
        heartbeatJob?.cancel()
        val jittered = (intervalMs * 0.9).toLong()
        lastAckAtMs = SystemClock.elapsedRealtime()
        heartbeatJob = externalScope.launch {
            while (isActive && isOpen) {
                delay(jittered)
                if (!isActive || !isOpen) break
                if (SystemClock.elapsedRealtime() - lastAckAtMs > intervalMs + 15_000L) {
                    close(4000, "heartbeat timeout")
                    break
                }
                heartbeat(currentSeq)
            }
        }
    }

    private fun wrapOp(op: Int, d: JsonObject): String = buildJsonObject {
        put("op", op)
        put("d", d)
    }.toString()

    fun markReady() = reconnectBackoff.reset()

    fun resetForFreshIdentify() {
        forgetSession()
        reconnectBackoff.reset()
    }

    private fun forgetSession() {
        _sessionId = null
        currentSeq = 0
        gatewayUrl = DEFAULT_GATEWAY_URL
    }

    companion object {
        private const val GATEWAY_QUERY = "v=10&encoding=json"
        private const val DEFAULT_GATEWAY_URL = "wss://gateway.discord.gg/?$GATEWAY_QUERY"
        private const val DEFAULT_HEARTBEAT_MS = 41250L

        private const val OP_DISPATCH = 0
        private const val OP_HEARTBEAT = 1
        private const val OP_IDENTIFY = 2
        private const val OP_RESUME = 6
        private const val OP_RECONNECT = 7
        private const val OP_INVALID_SESSION = 9
        private const val OP_HELLO = 10
        private const val OP_HEARTBEAT_ACK = 11

        // Discord sends resume_gateway_url without a query, but a resume must keep the version and encoding.
        internal fun discordResumeGatewayUrl(resumeUrl: String): String = "${resumeUrl.substringBefore('?').trimEnd('/')}/?$GATEWAY_QUERY"
    }
}
