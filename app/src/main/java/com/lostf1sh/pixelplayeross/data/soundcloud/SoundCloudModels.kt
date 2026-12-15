package com.lostf1sh.pixelplayeross.data.soundcloud

/** A SoundCloud track as search and playlists report it. Not yet a `Song`: see docs/SOUNDCLOUD_PLAN.md. */
data class SoundCloudTrack(
    /** `artist/track` permalink path, see [SoundCloudIds]. */
    val ref: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val url: String,
    val thumbnailUrl: String?
) {
    val playbackUri: String get() = SoundCloudIds.uriOf(ref)
    val songId: Long get() = SoundCloudIds.songId(ref)
}

data class SoundCloudPlaylist(
    val url: String,
    val title: String,
    val owner: String,
    val thumbnailUrl: String?,
    val tracks: List<SoundCloudTrack>,
    /** Items in the playlist that could not be mapped to a track (deleted / not a stream). */
    val skippedCount: Int = 0
)

enum class SoundCloudDelivery { PROGRESSIVE, HLS }

/** One audio stream a track offers, reduced to what the choice needs. */
data class SoundCloudAudioStream(
    val url: String,
    val delivery: SoundCloudDelivery,
    /** kbit/s, or <= 0 when unknown. */
    val bitrateKbps: Int
)

/** A resolved stream and how it should be fetched. */
data class SoundCloudStream(val url: String, val delivery: SoundCloudDelivery, val bitrateKbps: Int)

/**
 * Picks the stream to play.
 *
 * Progressive wins over HLS even when the HLS rendition has a higher bitrate: a progressive URL is
 * one plain file that answers range requests, so ExoPlayer seeks instantly, our stream proxy can
 * relay it like Navidrome, and the downloader can save it with a normal GET. HLS is a playlist of
 * segments that needs a separate media source and cannot be saved as one file. HLS is only the
 * fallback when no progressive stream exists. Within a delivery type the highest bitrate wins.
 */
internal fun chooseSoundCloudStream(streams: List<SoundCloudAudioStream>): SoundCloudStream? {
    val usable = streams.filter { it.url.startsWith("http", ignoreCase = true) }
    val pick = usable.filter { it.delivery == SoundCloudDelivery.PROGRESSIVE }.maxByOrNull { it.bitrateKbps }
        ?: usable.filter { it.delivery == SoundCloudDelivery.HLS }.maxByOrNull { it.bitrateKbps }
        ?: return null
    return SoundCloudStream(pick.url, pick.delivery, pick.bitrateKbps)
}
