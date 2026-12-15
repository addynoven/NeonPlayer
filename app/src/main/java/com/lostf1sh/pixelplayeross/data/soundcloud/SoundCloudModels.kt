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

/** A playlist as search lists it. [id] is `sc~user~name`, see [SoundCloudIds.playlistIdOf]. */
data class SoundCloudPlaylistSummary(
    val id: String,
    val title: String,
    val uploader: String?,
    val trackCount: Long?,
    val thumbnailUrl: String?
)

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
    val bitrateKbps: Int,
    /** Opus in an Ogg container: ExoPlayer's HLS source cannot play it, so it is never chosen. */
    val isOpus: Boolean = false
)

/** The mime type that makes ExoPlayer build an HLS media source for a `soundcloud://` item. */
const val SOUNDCLOUD_HLS_MIME_TYPE = "application/x-mpegURL"

/** A resolved stream and how it should be fetched. */
data class SoundCloudStream(val url: String, val delivery: SoundCloudDelivery, val bitrateKbps: Int)

/**
 * Picks the stream to play: **HLS first** (mp3 or aac, never opus), progressive only as a fallback.
 *
 * SoundCloud now offers progressive MP3 for few tracks but HLS for all of them. ExoPlayer must be
 * told "this item is HLS" when the item is built (see [SOUNDCLOUD_HLS_MIME_TYPE]), before any
 * network call, so playback has to commit to HLS and the choice here has to agree with it. HLS
 * plays natively through media3's HlsMediaSource, seeking included. A progressive stream is still
 * returned for tracks that have nothing else (the player cannot use it; downloads can).
 * Within a delivery type the highest bitrate wins.
 */
internal fun chooseSoundCloudStream(streams: List<SoundCloudAudioStream>): SoundCloudStream? {
    val usable = streams.filter { it.url.startsWith("http", ignoreCase = true) && !it.isOpus }
    val pick = usable.filter { it.delivery == SoundCloudDelivery.HLS }.maxByOrNull { it.bitrateKbps }
        ?: usable.filter { it.delivery == SoundCloudDelivery.PROGRESSIVE }.maxByOrNull { it.bitrateKbps }
        ?: return null
    return SoundCloudStream(pick.url, pick.delivery, pick.bitrateKbps)
}
