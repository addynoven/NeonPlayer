/*
 * Copyright (C) Metrolist contributors (MetrolistGroup/Metrolist, GPL-3.0).
 * Ported from Metrolist (GPL-3.0): shared/.../viewmodels/HomeViewModel.kt (loadHomeData, loadMoreSections,
 * the explore + charts + moods discovery sections, the local keep-listening / forgotten-favourites / quick-picks
 * seeds and the "Similar to" rows) and shared/.../api/YouTubeBrowseOperations.kt (getHomePageData).
 * Adapted for NeonPlayer: the listening data comes from our song_engagements table instead of Metrolist's event table.
 */
package com.lostf1sh.pixelplayeross.data.youtube.innertube

import com.lostf1sh.pixelplayeross.data.database.EngagementDao
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** The rows built from what the listener played, shown when they have YouTube history. */
data class YtPersonalRows(
    val quickPicks: List<SongItem> = emptyList(),
    val keepListening: List<SongItem> = emptyList(),
    val forgottenFavorites: List<SongItem> = emptyList(),
    val similar: List<YtSimilarRow> = emptyList(),
)

@Singleton
class YtMusicHomeRepository @Inject constructor(
    private val client: YtMusicClient,
    private val engagementDao: EngagementDao,
    private val musicDao: MusicDao,
) {
    private data class Cached<T>(val value: T, val atMs: Long)

    private val relatedCache = ConcurrentHashMap<String, Cached<WatchQueue>>()
    private val artistPageCache = ConcurrentHashMap<String, Cached<ArtistPage?>>()
    private val albumPageCache = ConcurrentHashMap<String, Cached<AlbumPage?>>()

    /**
     * The first Home page: the personalised home shelves, the explore shelves (new releases, moods and
     * genres) and the charts, the three sources Metrolist merges. Each source fails on its own; the call
     * fails only when none of them answered.
     */
    suspend fun loadHome(): YtHomeFeed = coroutineScope {
        val home = async { runCatching { client.home() } }
        val explore = async { runCatching { client.explore() } }
        val charts = async { runCatching { client.charts() } }
        val homeResult = home.await()
        val exploreResult = explore.await()
        val chartsResult = charts.await()
        val homePage = homeResult.getOrNull()
        val pages = listOfNotNull(homePage, exploreResult.getOrNull(), chartsResult.getOrNull())
        if (pages.isEmpty()) throw (homeResult.exceptionOrNull() ?: IllegalStateException("YouTube Music Home is unavailable"))
        val sections = pages.fold(emptyList<Section>()) { acc, page -> YtHomeSections.mergeSections(acc, page.sections) }
            .filterNot(::isPodcastOnly)
        YtHomeSections.classify(
            sections = sections,
            chips = homePage?.chips.orEmpty().filterNot { it.id.startsWith("FEmusic_podcast") },
            continuation = homePage?.continuation,
        )
    }

    /** The next page of home shelves, appended to [feed] (Metrolist `loadMoreSections`). */
    suspend fun loadMore(feed: YtHomeFeed): YtHomeFeed {
        val token = feed.continuation ?: return feed
        val page = client.moreSections(token)
        val more = YtHomeSections.classify(page.sections.filterNot(::isPodcastOnly), continuation = page.continuation)
        return feed.copy(
            quickPicks = (feed.quickPicks + more.quickPicks).distinctBy { it.id },
            keepListening = (feed.keepListening + more.keepListening).distinctBy { it.id },
            forgottenFavorites = (feed.forgottenFavorites + more.forgottenFavorites).distinctBy { it.id },
            newReleases = (feed.newReleases + more.newReleases).distinctBy { it.id },
            charts = (feed.charts + more.charts).distinctBy { it.id },
            albumCharts = (feed.albumCharts + more.albumCharts).distinctBy { it.id },
            communityPlaylists = (feed.communityPlaylists + more.communityPlaylists).distinctBy { it.id },
            moodsAndGenres = (feed.moodsAndGenres + more.moodsAndGenres).distinctBy { it.id to it.params },
            similar = feed.similar + more.similar,
            sections = YtHomeSections.mergeSections(feed.sections, more.sections),
            continuation = more.continuation?.takeIf { it.token != token.token },
        )
    }

    /** A home chip (a mood such as "Relax"): the same page shape with that chip's params. */
    suspend fun loadChip(chip: BrowseLink): YtHomeFeed {
        val page = client.browsePage(chip.id, chip.params)
        return YtHomeSections.classify(page.sections.filterNot(::isPodcastOnly), chips = emptyList(), continuation = page.continuation)
    }

    /** A page opened from a mood or genre button, a "more" link or a chart. */
    suspend fun browse(browseId: String, params: String?): BrowsePage = client.browsePage(browseId, params)

    suspend fun artist(browseId: String): ArtistPage? = cachedPage(artistPageCache, browseId) { client.artistPage(browseId) }

    suspend fun album(browseId: String): AlbumPage? = cachedPage(albumPageCache, browseId) { client.albumPage(browseId) }

    private suspend fun <T> cachedPage(cache: ConcurrentHashMap<String, Cached<T?>>, key: String, load: suspend () -> T?): T? {
        cache[key]?.takeIf { now() - it.atMs < PAGE_TTL_MS }?.let { return it.value }
        val value = load()
        if (value != null) cache[key] = Cached(value, now())
        return value
    }

    /**
     * Keep listening, forgotten favourites, quick picks and "Similar to" rows from what was played.
     * Empty (no network calls) until the listener has played YouTube songs.
     */
    suspend fun personalRows(): YtPersonalRows {
        val now = now()
        val topEngagement = engagementDao.getTopPlayedSongs(TOP_LIMIT)
        val recentEngagement = engagementDao.getRecentlyPlayedSongs(RECENT_LIMIT)
        val ids = (topEngagement + recentEngagement).mapNotNull { it.songId.toLongOrNull() }.distinct()
        if (ids.isEmpty()) return YtPersonalRows()
        val songs = musicDao.getSongsByIdsListSimple(ids).filter { it.sourceType == SourceType.YOUTUBE }.associateBy { it.id.toString() }
        if (songs.isEmpty()) return YtPersonalRows()

        fun item(entity: SongEntity): SongItem = entity.toYtSongItem()
        val recent = recentEngagement.filter { it.songId in songs }
        val top = topEngagement.filter { it.songId in songs }

        // Metrolist: mostPlayedSongs over the last 30 days, limit 20.
        val keepListening = recent
            .filter { it.lastPlayedTimestamp > now - DAY_MS * 30 }
            .sortedByDescending { it.playCount }
            .take(20)
            .map { item(songs.getValue(it.songId)) }
        // Metrolist: songs whose old listening dwarfs the last month's. Approximated from play count and recency.
        val forgotten = top
            .filter { it.playCount >= 2 && it.lastPlayedTimestamp in 1 until now - DAY_MS * 30 }
            .take(20)
            .map { item(songs.getValue(it.songId)) }

        // Seeds as in SongDao.quickPicks: the last 5 played plus the most played.
        val seeds = (recent.take(5) + top.take(10)).distinctBy { it.songId }.map { songs.getValue(it.songId) }
        val queues = relatedFor(seeds.map { it.videoId() })
        val related = queues.mapValues { (_, queue) -> queue.items.items }
        val ranked = YtHomeSections.rankQuickPicks(related, seedIds = related.keys)
        val quickPicks = YtHomeSections.classicQuickPicks(ranked, forgotten)

        val similar = similarRows(top.map { songs.getValue(it.songId) to it.playCount }, queues)
        return YtPersonalRows(quickPicks, keepListening, forgotten, similar)
    }

    private suspend fun relatedFor(videoIds: List<String>): Map<String, WatchQueue> = coroutineScope {
        val gate = Semaphore(RELATED_PARALLELISM)
        videoIds.distinct().map { id ->
            async {
                gate.withPermit {
                    relatedCache[id]?.takeIf { now() - it.atMs < PAGE_TTL_MS }?.let { return@async id to it.value }
                    try {
                        val queue = client.watchQueue(videoId = id, playlistId = "RDAMVM$id") // Metrolist startRadioQueue mix id
                        relatedCache[id] = Cached(queue, now())
                        id to queue
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Related songs failed for %s", id)
                        null
                    }
                }
            }
        }.mapNotNull { it.await() }.toMap()
    }

    /** "Similar to <artist>" for the three artists the listener played most. */
    private suspend fun similarRows(played: List<Pair<SongEntity, Int>>, queues: Map<String, WatchQueue>): List<YtSimilarRow> = coroutineScope {
        val plays = LinkedHashMap<String, Int>()
        val firstSong = HashMap<String, SongEntity>()
        for ((song, count) in played) {
            plays[song.artistName] = (plays[song.artistName] ?: 0) + count
            firstSong.putIfAbsent(song.artistName, song)
        }
        plays.entries.sortedByDescending { it.value }.take(SIMILAR_ARTISTS).map { (name, _) ->
            async {
                val song = firstSong.getValue(name)
                val channelId = queues[song.videoId()]?.items?.items
                    ?.firstOrNull { it.id == song.videoId() }
                    ?.artists?.firstOrNull { it.id != null && it.name.equals(name, ignoreCase = true) }?.id
                    ?: queues[song.videoId()]?.items?.items?.firstOrNull { it.id == song.videoId() }?.artists?.firstOrNull { it.id != null }?.id
                    ?: return@async null
                try {
                    val page = artist(channelId) ?: return@async null
                    YtHomeSections.similarRow(page.artist, page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Similar artists failed for %s", name)
                    null
                }
            }
        }.mapNotNull { it.await() }
    }

    private fun isPodcastOnly(section: Section): Boolean =
        section.items.isNotEmpty() && section.items.all { it is EpisodeItem || it is PodcastItem } ||
            section.more?.id?.startsWith("FEmusic_top_non_music_audio") == true

    private fun now() = System.currentTimeMillis()

    private companion object {
        const val DAY_MS = 86_400_000L
        const val PAGE_TTL_MS = 30L * 60 * 1000
        const val TOP_LIMIT = 60
        const val RECENT_LIMIT = 40
        const val SIMILAR_ARTISTS = 3
        const val RELATED_PARALLELISM = 4
    }
}

internal fun SongEntity.videoId(): String = contentUriString.removePrefix("youtube://")

internal fun SongEntity.toYtSongItem(): SongItem = SongItem(
    id = videoId(),
    title = title,
    thumbnail = albumArtUriString,
    artists = listOf(ArtistRef(artistName, null)),
    durationSeconds = (duration / 1000L).toInt().takeIf { it > 0 },
)
