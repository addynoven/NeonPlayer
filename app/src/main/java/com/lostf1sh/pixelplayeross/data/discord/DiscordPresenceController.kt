/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * Ported from Metrolist (GPL-3.0): shared/src/commonMain/kotlin/com/metrolist/shared/discord/DiscordRpcManager.kt
 * (connect/identify/ready flow, token refresh, presence publishing, external-asset images,
 * 10 s paused presence, idle disconnect). Condensed: the activity template editor and buttons
 * are not ported, and the state is reconciled in one place instead of several flows.
 */
package com.lostf1sh.pixelplayeross.data.discord

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.Player
import com.lostf1sh.pixelplayeross.BuildConfig
import com.lostf1sh.pixelplayeross.data.neon.IncognitoGate
import com.lostf1sh.pixelplayeross.data.neon.NeonSettings
import com.lostf1sh.pixelplayeross.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

enum class DiscordStatus { Disconnected, Connecting, Connected }

data class DiscordUser(val id: String, val username: String, val name: String)

/** What the player was doing when the hook last fired. */
internal data class PlaybackSnapshot(
    val mediaId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val speed: Float,
)

@Singleton
class DiscordPresenceController @Inject constructor(
    private val tokens: DiscordTokenStore,
    private val httpClient: OkHttpClient,
    @AppScope private val scope: CoroutineScope,
) {
    private val appId: String = BuildConfig.DISCORD_APP_ID
    val isConfigured: Boolean get() = appId.isNotBlank()

    private val assets = DiscordExternalAssets()
    private val mutex = Mutex()

    private val _status = MutableStateFlow(DiscordStatus.Disconnected)
    val status: StateFlow<DiscordStatus> = _status.asStateFlow()
    private val _user = MutableStateFlow<DiscordUser?>(null)
    val user: StateFlow<DiscordUser?> = _user.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    val loggedIn: StateFlow<Boolean> = tokens.loggedIn

    @Volatile private var snapshot: PlaybackSnapshot? = null
    @Volatile private var accessToken: String? = tokens.accessToken()
    @Volatile private var ready = false
    @Volatile private var gatewayRequested = false
    private var lastPayload: ActivityPayload? = null
    private var pendingPayload: ActivityPayload? = null
    private var needsResend = true
    private var presenceCleared = true
    private var pausedSince = 0L
    private var idleJob: Job? = null
    private var pausedJob: Job? = null
    private var imageJob: Job? = null
    private var profileJob: Job? = null
    private val refreshBackoff = DiscordReconnectBackoff()

    private val gateway = DiscordGateway(
        appId = appId,
        tokenProvider = { "Bearer ${accessToken.orEmpty()}" },
        externalScope = scope,
        httpClient = httpClient,
        connectionAllowed = ::connectionAllowed,
    )
    private val sender = DiscordPresenceSender(scope, send = { gateway.sendAndAwait(it) })

    init {
        scope.launch { gateway.events.collect { handleGatewayEvent(it) } }
        // Incognito stops presence at once.
        scope.launch { NeonSettings.incognito.collect { reconcile() } }
        if (accessToken != null) scope.launch { fetchProfile() }
    }

    private fun connectionAllowed() = isConfigured && gatewayRequested && accessToken != null && IncognitoGate.canRecord()

    // --- Player hook -----------------------------------------------------------------------

    /** Called from the player listener hooks (main thread) whenever play state or the item changes. */
    fun onPlayerState(player: Player) {
        if (!isConfigured || accessToken == null) return
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() }
        snapshot = if (item == null || meta == null || title == null) {
            null
        } else {
            PlaybackSnapshot(
                mediaId = item.mediaId,
                title = title,
                artist = meta.artist?.toString()?.takeIf { it.isNotBlank() } ?: "",
                album = meta.albumTitle?.toString()?.takeIf { it.isNotBlank() },
                artworkUrl = meta.artworkUri?.toString()?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                playing = player.isPlaying,
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it > 0 } ?: 0L,
                speed = player.playbackParameters.speed,
            )
        }
        scope.launch { reconcile() }
    }

    // --- Account ---------------------------------------------------------------------------

    fun beginLogin(context: Context) {
        if (!isConfigured) return
        _error.value = null
        val session = DiscordAuth(httpClient, appId).createSession()
        tokens.savePendingSession(session)
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.authorizeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Handles the `neonplayer-auth://discord/callback` redirect. Returns true if the uri was ours. */
    fun handleRedirect(uri: Uri): Boolean {
        if (uri.scheme != "neonplayer-auth" || uri.host != "discord") return false
        val code = uri.getQueryParameter("code")
        val state = uri.getQueryParameter("state")
        val pending = tokens.takePendingSession()
        if (code == null || state == null || pending == null) {
            _error.value = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error") ?: "Sign-in was cancelled"
            return true
        }
        scope.launch {
            try {
                val result = DiscordAuth(httpClient, appId).exchangeCode(code, pending.first, state, pending.second)
                tokens.storeFull(result.accessToken, result.refreshToken, result.expiresInSec)
                accessToken = result.accessToken
                _error.value = null
                fetchProfile()
                reconcile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: DiscordAuthException) {
                Timber.w(e, "Discord sign-in failed")
                _error.value = e.message
            }
        }
        return true
    }

    fun logout() {
        scope.launch {
            mutex.withLock {
                accessToken = null
                tokens.clear()
                _user.value = null
                _error.value = null
                snapshot = null
                profileJob?.cancel()
                suspendGateway(sendClear = ready)
            }
        }
    }

    // --- Reconcile -------------------------------------------------------------------------

    private suspend fun reconcile(): Unit = mutex.withLock {
        val snap = snapshot
        val wanted = isConfigured && accessToken != null && IncognitoGate.canRecord() && snap != null
        if (!wanted) {
            pausedJob?.cancel()
            pausedSince = 0L
            clearPresence()
            scheduleIdleDisconnect()
            return@withLock
        }
        idleJob?.cancel()
        if (snap!!.playing) {
            pausedJob?.cancel()
            pausedSince = 0L
        } else if (pausedSince == 0L) {
            // Metrolist keeps a "paused" presence for ten seconds, then clears it.
            pausedSince = System.currentTimeMillis()
            pausedJob?.cancel()
            pausedJob = scope.launch {
                delay(PAUSED_PRESENCE_MS)
                snapshot = snapshot?.takeIf { it.playing }
                reconcile()
            }
        }
        gatewayRequested = true
        if (!ready) {
            connectGateway()
            return@withLock
        }
        publish(snap)
    }

    private fun scheduleIdleDisconnect() {
        idleJob?.cancel()
        if (!gatewayRequested) return
        idleJob = scope.launch {
            delay(IDLE_GRACE_MS)
            mutex.withLock { suspendGateway(sendClear = false) }
        }
    }

    private suspend fun connectGateway() {
        if (_status.value == DiscordStatus.Connecting) return
        _status.value = DiscordStatus.Connecting
        try {
            val token = freshToken() ?: run { _status.value = DiscordStatus.Disconnected; return }
            gateway.resetForFreshIdentify()
            if (gateway.connect()) gateway.identify("Bearer $token") else _status.value = DiscordStatus.Disconnected
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.w(e, "Discord connect failed")
            _status.value = DiscordStatus.Disconnected
            _error.value = e.message
        }
    }

    /** Access token, refreshed first when it expires within the hour (as in Metrolist's reconnect). */
    private suspend fun freshToken(rejected: Boolean = false): String? {
        val token = accessToken ?: return null
        val expiresAt = tokens.expiresAt()
        val nowSec = System.currentTimeMillis() / 1000
        if (!rejected && !(expiresAt > 0 && expiresAt - nowSec < 3600)) return token
        val refresh = tokens.refreshToken()
        if (refresh == null) {
            if (rejected) _error.value = "Discord session expired, sign in again"
            return if (rejected) null else token
        }
        return try {
            val res = DiscordAuth(httpClient, appId).refresh(refresh)
            tokens.storeFull(res.accessToken, res.refreshToken, res.expiresInSec)
            accessToken = res.accessToken
            res.accessToken
        } catch (e: CancellationException) {
            throw e
        } catch (e: DiscordAuthException.InvalidGrant) {
            accessToken = null
            tokens.clear()
            _user.value = null
            _error.value = "Discord session expired, sign in again"
            null
        } catch (e: DiscordAuthException) {
            Timber.w(e, "Discord token refresh failed")
            if (rejected) null else token
        }
    }

    private suspend fun suspendGateway(sendClear: Boolean) {
        idleJob?.cancel()
        imageJob?.cancel()
        sender.reset()
        val finalFrame = if (sendClear) DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = emptyList()) else null
        gatewayRequested = false
        ready = false
        lastPayload = null
        pendingPayload = null
        needsResend = true
        presenceCleared = true
        kotlinx.coroutines.withTimeoutOrNull(750) { gateway.suspendConnection(finalFrame) }
        _status.value = DiscordStatus.Disconnected
    }

    // --- Presence --------------------------------------------------------------------------

    private fun clearPresence() {
        imageJob?.cancel()
        if (!ready || presenceCleared) return
        presenceCleared = true
        lastPayload = null
        pendingPayload = null
        sender.submit(
            DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = emptyList()),
            onSuccess = {},
            onFailure = { presenceCleared = false },
        )
    }

    private fun publish(snap: PlaybackSnapshot) {
        val cachedImage = snap.artworkUrl?.let { assets.peekCache(it) }
        sendPresence(snap, cachedImage)
        val url = snap.artworkUrl
        if (url != null && cachedImage == null && imageJob?.isActive != true) {
            imageJob = scope.launch {
                val token = accessToken ?: return@launch
                val resolved = assets.resolveAll(listOf(url), appId, "Bearer $token", httpClient, DiscordSuperProperties.base64(tokens))
                val image = resolved[url] ?: return@launch
                mutex.withLock {
                    val latest = snapshot ?: return@withLock
                    if (ready && latest.mediaId == snap.mediaId) sendPresence(latest, image)
                }
            }
        }
    }

    private fun sendPresence(snap: PlaybackSnapshot, largeImage: String?) {
        val now = System.currentTimeMillis()
        val ts = discordPlaybackTimestamps(now, snap.positionMs, snap.durationMs, snap.speed, snap.playing)
        val payload = DiscordPresence.activity(snap, appId, largeImage, ts)
        if (!shouldSendDiscordPresence(lastPayload, pendingPayload, payload, needsResend)) return
        pendingPayload = payload
        presenceCleared = false
        sender.submit(
            DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = listOf(payload)),
            onSuccess = {
                if (pendingPayload == payload) {
                    lastPayload = payload
                    needsResend = false
                    pendingPayload = null
                }
            },
            onFailure = { needsResend = true },
        )
    }

    // --- Gateway events --------------------------------------------------------------------

    private suspend fun handleGatewayEvent(event: GatewayEvent) {
        if (!connectionAllowed()) return
        when (event) {
            GatewayEvent.Ready, GatewayEvent.Resumed -> {
                gateway.markReady()
                if (event == GatewayEvent.Ready) {
                    gateway.sendAndAwait(DiscordPresence.buildPresenceUpdate(PresenceStatus.Online, activities = emptyList()))
                }
                ready = true
                needsResend = true
                _status.value = DiscordStatus.Connected
                _error.value = null
                sender.setReady(true)
                reconcile()
            }
            is GatewayEvent.Disconnected -> {
                ready = false
                sender.setReady(false)
                needsResend = true
                _status.value = DiscordStatus.Disconnected
            }
            is GatewayEvent.Fatal -> _error.value = "Discord rejected the gateway configuration"
            GatewayEvent.RefreshToken -> mutex.withLock {
                if (freshToken(rejected = true) != null) connectGateway()
            }
            else -> Unit
        }
    }

    private suspend fun fetchProfile() {
        val token = accessToken ?: return
        profileJob?.cancel()
        profileJob = scope.launch {
            val user = runCatching {
                withContext(Dispatchers.IO) {
                    val request = Request.Builder().url("https://discord.com/api/v10/users/@me").header("Authorization", "Bearer $token").build()
                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val json = Json.parseToJsonElement(response.body.string()).jsonObject
                        val username = json["username"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        DiscordUser(
                            id = json["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            username = username,
                            name = json["global_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: username,
                        )
                    }
                }
            }.getOrNull()
            if (accessToken == token) _user.value = user
        }
    }

    private companion object {
        const val PAUSED_PRESENCE_MS = 10_000L
        const val IDLE_GRACE_MS = 30_000L
    }
}

internal fun DiscordPresence.activity(snap: PlaybackSnapshot, appId: String, largeImage: String?, ts: DiscordPlaybackTimestamps): ActivityPayload =
    ActivityPayload(
        name = "NeonPlayer",
        type = ActivityType.Listening.code,
        applicationId = appId,
        details = if (snap.playing) snap.title else "Paused: ${snap.title}",
        state = snap.artist.ifBlank { null },
        largeImage = largeImage,
        largeText = snap.album,
        startMs = ts.start.takeIf { it > 0 },
        endMs = ts.end?.takeIf { it > 0 },
    )
