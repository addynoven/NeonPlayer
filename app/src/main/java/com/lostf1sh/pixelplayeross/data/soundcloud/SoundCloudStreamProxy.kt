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
        // The relay serves one plain file. Playback uses HLS and bypasses it (see resolveForEngine);
        // this stays for progressive-only tracks, e.g. a later downloader.
        val stream = repository.resolveStream(id).getOrNull() ?: return null
        return stream.url.takeIf { stream.delivery == SoundCloudDelivery.PROGRESSIVE }
    }

    private data class Resolved(val url: String, val atMs: Long)

    private val hlsUrls = java.util.concurrent.ConcurrentHashMap<String, Resolved>()

    private fun freshHls(ref: String): String? =
        hlsUrls[ref]?.takeIf { System.currentTimeMillis() - it.atMs < HLS_URL_TTL_MS }?.url

    /**
     * Engine fast path (no network): the HLS playlist URL if this track was resolved a moment ago,
     * else null so the engine falls back to [resolveForEngine].
     */
    fun resolveSoundCloudUri(uriString: String): String? =
        SoundCloudIds.refOfUri(uriString)?.let(::freshHls)

    /**
     * What `DualPlayerEngine` calls for a `soundcloud://` item: the HLS playlist URL, handed to
     * ExoPlayer directly (its HLS source fetches the segments, and seeking is native). The item is
     * typed HLS by its mime type, so a track with no playable HLS stream returns null: the raw URI
     * then fails and the queue skips it, like any unavailable track.
     */
    suspend fun resolveForEngine(uriString: String): Uri? {
        val ref = SoundCloudIds.refOfUri(uriString) ?: return null
        freshHls(ref)?.let { return Uri.parse(it) }
        val stream = repository.resolveStream(ref).getOrNull() ?: return null
        if (stream.delivery != SoundCloudDelivery.HLS ||
            !stream.url.startsWith("https://") ||
            !SoundCloudUserAgent.isSoundCloudHost(Uri.parse(stream.url).host)
        ) {
            Timber.tag(proxyTag).w("No usable HLS stream for %s", ref)
            return null
        }
        hlsUrls[ref] = Resolved(stream.url, System.currentTimeMillis())
        return Uri.parse(stream.url)
    }

    private companion object {
        const val HLS_URL_TTL_MS = 20L * 60 * 1000
    }
}
