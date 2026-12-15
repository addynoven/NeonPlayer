package com.lostf1sh.pixelplayeross.data.soundcloud

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * SoundCloud serves a mobile site with no `client_id` in it to any User-Agent containing
 * "Android" (it redirects to m.soundcloud.com), and NewPipe cannot find the id there. The app-wide
 * OkHttp client forces `PixelPlayerOSS/1.0 (Android; ...)` on every request, which also overwrites
 * the desktop agent NewPipe sets. This network interceptor runs after that application interceptor
 * and puts a desktop Firefox agent back, for SoundCloud hosts only. Other hosts are untouched.
 */
object SoundCloudUserAgent {
    const val DESKTOP = "Mozilla/5.0 (Windows NT 10.0; rv:140.0) Gecko/20100101 Firefox/140.0"

    /** True for soundcloud.com, sndcdn.com, soundcloud.cloud (the HLS playlist host) and any subdomain of them (api-v2, a-v2, cf-media, ...). */
    fun isSoundCloudHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "soundcloud.com" || h.endsWith(".soundcloud.com") ||
            h == "sndcdn.com" || h.endsWith(".sndcdn.com") ||
            h == "soundcloud.cloud" || h.endsWith(".soundcloud.cloud")
    }

    /** The User-Agent to send to [host]: desktop for SoundCloud, [current] (unchanged) otherwise. */
    fun forHost(host: String?, current: String?): String? =
        if (isSoundCloudHost(host)) DESKTOP else current

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        if (isSoundCloudHost(request.url.host)) {
            chain.proceed(request.newBuilder().header("User-Agent", DESKTOP).build())
        } else {
            chain.proceed(request)
        }
    }

    fun OkHttpClient.withSoundCloudUserAgent(): OkHttpClient =
        newBuilder().addNetworkInterceptor(interceptor).build()
}
