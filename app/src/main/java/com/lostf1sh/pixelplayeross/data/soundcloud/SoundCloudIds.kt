package com.lostf1sh.pixelplayeross.data.soundcloud

import java.net.URI

/**
 * Identity helpers for SoundCloud tracks: the playable `soundcloud://` URI, the permalink it maps
 * back to, and the synthetic numeric ids rows get so they can share tables with local music.
 *
 * A track is addressed by its permalink path `artist/track` (lower case, as SoundCloud serves it):
 * `https://soundcloud.com/artist/track` <-> `soundcloud://artist/track`. The path is what a search
 * hit, a playlist item and a pasted link all have in common, and it is a stable public identifier.
 *
 * Ids live in bands 16-18 trillion. YouTube uses 7-8, Navidrome 9-11, Jellyfin 12-15 (see
 * `YouTubeIds`, `NavidromeRepository`, `JellyfinRepository`), so nothing here can collide. Song ids
 * use a 64-bit hash (FNV-1a) instead of `String.hashCode()` so two tracks in a big library are
 * far less likely to land on one id; it is also stable across JVMs and app versions.
 */
internal object SoundCloudIds {
    const val SCHEME = "soundcloud"
    const val URI_PREFIX = "soundcloud://"

    private const val SONG_OFFSET = 16_000_000_000_000L
    private const val ARTIST_OFFSET = 17_000_000_000_000L
    private const val ALBUM_OFFSET = 18_000_000_000_000L
    private const val RANGE = 1_000_000_000_000L

    /** One permalink segment: SoundCloud allows letters, digits, `-` and `_`. */
    private val BARE_REF = Regex("^[A-Za-z0-9_-]+/[A-Za-z0-9_-]+$")
    private val SEGMENT = Regex("^[A-Za-z0-9_-]{1,255}$")

    // Path segments that are site pages, not users.
    private val RESERVED_USERS = setOf(
        "discover", "search", "stream", "you", "upload", "charts", "pages", "settings",
        "notifications", "messages", "tags", "terms-of-use", "jobs", "popular", "mobile"
    )

    // Second path segments that make a link something other than a single track.
    private val NON_TRACK_SECOND = setOf("sets", "albums", "tracks", "likes", "reposts", "popular-tracks", "following", "followers", "comments")

    fun songId(ref: String): Long = SONG_OFFSET + fnv1a(ref.lowercase()).mod(RANGE)

    /**
     * The row id for a song whose [id] is either a ref (`artist/track`) or an id already produced
     * by [songId]. Same trap as `YouTubeIds.songRowId`: a `Song.id` is the stringified synthetic
     * id, and hashing it a second time would store the library row under an id the playlist does
     * not reference, so the playlist would open empty.
     */
    fun songRowId(id: String): Long {
        val numeric = id.toLongOrNull()
        return if (numeric != null && isSongId(numeric)) numeric else songId(id)
    }

    fun isSongId(id: Long): Boolean = id >= SONG_OFFSET && id < SONG_OFFSET + RANGE

    /**
     * The ref behind whatever URI the player is holding: the durable `soundcloud://a/b`, or the
     * local proxy URL `http://127.0.0.1:<port>/soundcloud/a~b?t=...`. Null for anything else.
     */
    fun refOfPlaybackUri(uri: String): String? {
        refOfUri(uri)?.let { return it }
        val marker = "/soundcloud/"
        val at = uri.indexOf(marker)
        if (at < 0 || !uri.startsWith("http://127.0.0.1")) return null
        return refOfProxyId(uri.substring(at + marker.length).substringBefore('?').substringBefore('/'))
    }

    fun artistId(artistName: String): Long = ARTIST_OFFSET + fnv1a(artistName).mod(RANGE)

    fun albumId(albumName: String): Long = ALBUM_OFFSET + fnv1a(albumName).mod(RANGE)

    /**
     * The `artist/track` ref of a track link, or null when [linkOrUri] is not a single-track link
     * (a playlist `/sets/`, a profile, a site page, or not SoundCloud at all). Accepts
     * `https://soundcloud.com/a/t`, `m.soundcloud.com`, `on.soundcloud.com` is NOT resolved (it is
     * a redirect), and an existing `soundcloud://a/t` URI. Query string and fragment are ignored.
     */
    fun trackRefOf(linkOrUri: String): String? {
        val text = linkOrUri.trim()
        val path = when {
            text.startsWith(URI_PREFIX, ignoreCase = true) -> text.substring(URI_PREFIX.length)
            BARE_REF.matches(text) -> text
            else -> {
                val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull()
                    ?: return null
                val host = uri.host?.lowercase() ?: return null
                if (host != "soundcloud.com" && host != "www.soundcloud.com" && host != "m.soundcloud.com") return null
                uri.path.orEmpty()
            }
        }
        val segments = path.substringBefore('?').substringBefore('#')
            .split('/').filter { it.isNotEmpty() }
        if (segments.size != 2) return null
        val (user, track) = segments
        if (!SEGMENT.matches(user) || !SEGMENT.matches(track)) return null
        if (user.lowercase() in RESERVED_USERS || track.lowercase() in NON_TRACK_SECOND) return null
        return "${user.lowercase()}/${track.lowercase()}"
    }

    /** True for a `/user/sets/name` playlist link (also `/user/albums`-style sets are rejected). */
    fun isPlaylistLink(link: String): Boolean {
        val uri = runCatching { URI(link.trim().let { if ("://" in it) it else "https://$it" }) }.getOrNull()
            ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host != "soundcloud.com" && host != "www.soundcloud.com" && host != "m.soundcloud.com") return false
        val seg = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        return seg.size == 3 && seg[1].equals("sets", ignoreCase = true) &&
            SEGMENT.matches(seg[0]) && SEGMENT.matches(seg[2])
    }

    private val PLAYLIST_ID = Regex("^sc~([a-z0-9_-]+)~([a-z0-9_-]+)$")

    /**
     * A playlist id usable wherever a YouTube playlist id travels (route argument, cache file name,
     * `YouTubePlaylistSummary.id`): `sc~user~name` for `soundcloud.com/user/sets/name`.
     */
    fun playlistIdOf(link: String): String? {
        if (!isPlaylistLink(link)) return null
        val seg = URI(link.trim().let { if ("://" in it) it else "https://$it" }).path
            .split('/').filter { it.isNotEmpty() }
        return "sc~${seg[0].lowercase()}~${seg[2].lowercase()}"
    }

    /** The playlist URL behind a [playlistIdOf] id, or null when [id] is not one. */
    fun playlistUrlOfId(id: String): String? =
        PLAYLIST_ID.matchEntire(id)?.destructured?.let { (user, name) -> "https://soundcloud.com/$user/sets/$name" }

    /** An `on.soundcloud.com/<code>` share link (it redirects to the real track or playlist). */
    fun isShortLink(link: String): Boolean {
        val uri = runCatching { URI(link.trim().let { if ("://" in it) it else "https://$it" }) }.getOrNull()
            ?: return false
        if (uri.host?.lowercase() != "on.soundcloud.com") return false
        val seg = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        return seg.size == 1 && SEGMENT.matches(seg[0])
    }

    /** A link the playlist importer can start from: a `/sets/` link or a short share link. */
    fun isImportableLink(link: String): Boolean = isPlaylistLink(link) || isShortLink(link)

    /** The player mime type for a queue URI: HLS for `soundcloud://`, null (let ExoPlayer infer) otherwise. */
    fun mimeTypeForUri(uri: String): String? =
        if (uri.startsWith(URI_PREFIX, ignoreCase = true)) SOUNDCLOUD_HLS_MIME_TYPE else null

    fun uriOf(ref: String): String = URI_PREFIX + ref

    fun permalinkOf(ref: String): String = "https://soundcloud.com/$ref"

    /** The ref inside a `soundcloud://` URI, or null if [uri] is not a valid one. */
    fun refOfUri(uri: String): String? =
        if (uri.startsWith(URI_PREFIX, ignoreCase = true)) trackRefOf(uri) else null

    /**
     * The ref as one URL path segment, for the local stream proxy route (`/soundcloud/{id}`):
     * `/` becomes `~`, which can never occur inside a permalink segment.
     */
    fun proxyIdOf(ref: String): String = ref.replace('/', '~')

    /** Inverse of [proxyIdOf]; null when [proxyId] is not a valid ref. */
    fun refOfProxyId(proxyId: String): String? = trackRefOf(proxyId.replace('~', '/'))

    /** The ref for a permalink as NewPipe reports it (`https://soundcloud.com/a/t`). */
    fun refOfPermalink(url: String): String? = trackRefOf(url)

    private fun fnv1a(text: String): Long {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (byte.toLong() and 0xff)) * 0x100000001b3L
        }
        return hash and Long.MAX_VALUE
    }
}
