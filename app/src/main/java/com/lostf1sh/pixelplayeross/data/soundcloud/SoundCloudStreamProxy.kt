package com.lostf1sh.pixelplayeross.data.soundcloud

import android.net.Uri
import com.lostf1sh.pixelplayeross.data.soundcloud.SoundCloudUserAgent.withSoundCloudUserAgent
import com.lostf1sh.pixelplayeross.data.stream.CloudStreamProxy
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local relay for `soundcloud://artist/track`, the SoundCloud twin of `YouTubeStreamProxy`.
 *
 * The player gets `http://127.0.0.1:<port>/soundcloud/artist~track?t=<token>` and this class
 * resolves the real CDN URL lazily through [SoundCloudRepository]. The base class caches it, relays
 * range requests (seeking), and on a 403/410 from the CDN evicts the cache and resolves a fresh URL
 * once, which is the expired-URL recovery YouTube has.
 *
 * Only progressive streams are relayed. An HLS-only track (rare) fails to resolve here and is
 * skipped like an unavailable one; HLS support is a later step.
 */
@Singleton
class SoundCloudStreamProxy @Inject constructor(
    private val repository: SoundCloudRepository,
    okHttpClient: OkHttpClient
) : CloudStreamProxy<String>(okHttpClient.withSoundCloudUserAgent()) {

    override val allowedHostSuffixes = setOf("sndcdn.com", "soundcloud.com", "soundcloud.cloud")
    override val cacheExpirationMs = 30L * 60 * 1000 // signed URLs live for a while; 30 min is safe
    override val proxyTag = "SoundCloudStreamProxy"
    override val routePath = "/soundcloud/{ref}"
    override val routeParamName = "ref"
    override val uriScheme = SoundCloudIds.SCHEME
    override val routePrefix = "/soundcloud"

    override fun parseRouteParam(value: String): String? = SoundCloudIds.refOfProxyId(value)

    override fun validateId(id: String): Boolean = SoundCloudIds.trackRefOf(id) == id

    override fun formatIdForUrl(id: String): String = SoundCloudIds.proxyIdOf(id)

    override fun extractIdFromUri(uri: Uri): String? = SoundCloudIds.refOfUri(uri.toString())

    override suspend fun resolveStreamUrl(id: String): String? {
        val stream = repository.resolveStream(id).getOrNull() ?: return null
        // Our relay can only serve one plain file; an HLS playlist URL would be fed to the
        // player as audio bytes. Treat it as unresolvable so the queue skips the track.
        if (stream.delivery != SoundCloudDelivery.PROGRESSIVE) {
            Timber.tag(proxyTag).w("No progressive stream for %s", id)
            return null
        }
        return stream.url
    }

    fun resolveSoundCloudUri(uriString: String): String? = resolveUri(uriString)

    /**
     * What `DualPlayerEngine` calls for a `soundcloud://` item: starts the server if needed,
     * warms the stream URL cache, and returns the local URL (or null, which leaves the raw URI
     * and lets the player error, so the queue skips the track).
     */
    suspend fun resolveForEngine(uriString: String): Uri? {
        if (!ensureReady(5_000L)) return null
        val id = SoundCloudIds.refOfUri(uriString) ?: return null
        runCatching { getOrFetchStreamUrl(id) }
            .onFailure { Timber.tag(proxyTag).w(it, "SoundCloud stream warm-up failed") }
        return resolveUri(uriString)?.let(Uri::parse)
    }
}
