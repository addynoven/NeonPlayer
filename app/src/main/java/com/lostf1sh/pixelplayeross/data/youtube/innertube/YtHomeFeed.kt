/*
 * Copyright (C) Metrolist contributors (MetrolistGroup/Metrolist, GPL-3.0).
 * Ported from Metrolist (GPL-3.0): shared/.../viewmodels/HomeViewModel.kt (findSectionsByBrowseId, findQuickPickSongs,
 * findSectionSongs, newReleasesFrom, findMoodsAndGenresByBrowseId, findSimilarRecommendations, classicQuickPicks),
 * shared/.../model/HomeSectionPolicy.kt (isQuickPicksSection, isHeardInShortsSection) and
 * shared/.../db/daos/SongDao.kt (the quickPicks ranking: related songs ordered by how many seeds refer to them).
 * Adapted for NeonPlayer: works on innertubex `Section`s; the local database parts are done by the repository.
 */
package com.lostf1sh.pixelplayeross.data.youtube.innertube

/** "Similar to <artist>": the source artist and the cards YouTube relates to it. */
data class YtSimilarRow(
    val artist: ArtistItem,
    val items: List<YTItem>,
)

/** The Home page, split the way Metrolist's `HomeUiState` splits it. */
data class YtHomeFeed(
    val chips: List<BrowseLink> = emptyList(),
    val quickPicks: List<SongItem> = emptyList(),
    val keepListening: List<SongItem> = emptyList(),
    val forgottenFavorites: List<SongItem> = emptyList(),
    val newReleases: List<AlbumItem> = emptyList(),
    val charts: List<SongItem> = emptyList(),
    val albumCharts: List<AlbumItem> = emptyList(),
    val communityPlaylists: List<PlaylistItem> = emptyList(),
    val moodsAndGenres: List<BrowseLink> = emptyList(),
    val similar: List<YtSimilarRow> = emptyList(),
    /** Every other shelf, in page order. */
    val sections: List<Section> = emptyList(),
    val continuation: PageContinuation? = null,
) {
    val isEmpty: Boolean
        get() = quickPicks.isEmpty() && keepListening.isEmpty() && forgottenFavorites.isEmpty() &&
            newReleases.isEmpty() && charts.isEmpty() && albumCharts.isEmpty() && communityPlaylists.isEmpty() &&
            moodsAndGenres.isEmpty() && similar.isEmpty() && sections.isEmpty()
}

internal object YtHomeSections {
    /** The browse id a shelf's "more" button opens. Metrolist's `HomeSection.browseId`. */
    private fun Section.browseId(): String? = more?.id

    private fun List<Section>.byBrowseId(prefix: String): List<Section> = filter { it.browseId()?.startsWith(prefix) == true }

    private fun Section.isHeardInShorts(): Boolean {
        val id = browseId()
        if (id?.startsWith("FEmusic_similar") == true || id?.startsWith("UC") == true) return false
        val normalized = id?.trim()?.removePrefix("VL")
        return normalized != null && (normalized.equals("SS", ignoreCase = true) || normalized.contains("shorts", ignoreCase = true))
    }

    private fun Section.isQuickPicks(): Boolean = browseId()?.startsWith("FEmusic_quickpicks") == true && !isHeardInShorts()

    private fun Section.isMoodsAndGenres(): Boolean =
        browseId()?.startsWith("FEmusic_moods_and_genres") == true && items.any { it is BrowseLink }

    private fun Section.isNewReleases(): Boolean =
        browseId()?.startsWith("FEmusic_new_releases") == true && !browseId()!!.endsWith("_videos")

    /**
     * Splits [sections] into the typed Home rows. Shelves nothing claims stay in `sections`, so an
     * anonymous page (which has none of the personal shelves) still shows everything YouTube sent.
     */
    fun classify(
        sections: List<Section>,
        chips: List<BrowseLink> = emptyList(),
        continuation: PageContinuation? = null,
    ): YtHomeFeed {
        val claimed = mutableSetOf<Section>()
        fun claim(found: List<Section>): List<Section> = found.also { claimed += it }

        val quickPicks = claim(sections.filter { it.isQuickPicks() }).flatMap { it.items.filterIsInstance<SongItem>() }
        val keepListening = claim(sections.byBrowseId("FEmusic_listen_again")).flatMap { it.items.filterIsInstance<SongItem>() }
        val forgotten = claim(sections.byBrowseId("FEmusic_forgotten_favorites")).flatMap { it.items.filterIsInstance<SongItem>() }
        val newReleases = claim(sections.filter { it.isNewReleases() }).flatMap { it.items.filterIsInstance<AlbumItem>() }
        val chartSections = claim(sections.byBrowseId("FEmusic_charts"))
        val community = claim(sections.byBrowseId("FEmusic_community")).flatMap { it.items.filterIsInstance<PlaylistItem>() }
        val moods = claim(sections.filter { it.isMoodsAndGenres() })
            .flatMap { it.items.filterIsInstance<BrowseLink>() }
            .distinctBy { it.id to it.params }
        // A "Similar to <artist>" shelf links its title to the artist (a UC... channel id) or carries
        // FEmusic_similar; the title is the artist's name.
        val similar = claim(sections.filter { it.browseId()?.let { id -> id.startsWith("FEmusic_similar") || id.startsWith("UC") } == true })
            .mapNotNull { section ->
                val items = section.items.distinctBy { it.id }
                if (items.isEmpty()) return@mapNotNull null
                YtSimilarRow(ArtistItem(id = section.browseId().orEmpty(), title = section.title.orEmpty(), thumbnail = null), items)
            }
        return YtHomeFeed(
            chips = chips,
            quickPicks = quickPicks.distinctBy { it.id },
            keepListening = keepListening.distinctBy { it.id },
            forgottenFavorites = forgotten.distinctBy { it.id },
            newReleases = newReleases.distinctBy { it.id },
            charts = chartSections.flatMap { it.items.filterIsInstance<SongItem>() }.distinctBy { it.id },
            albumCharts = chartSections.flatMap { it.items.filterIsInstance<AlbumItem>() }.distinctBy { it.id },
            communityPlaylists = community.distinctBy { it.id },
            moodsAndGenres = moods,
            similar = similar,
            sections = sections.filterNot { it in claimed },
            continuation = continuation,
        )
    }

    /** Merges two parsed pages, dropping repeated shelves (same title and first item). */
    fun mergeSections(first: List<Section>, second: List<Section>): List<Section> {
        val seen = mutableSetOf<Pair<String?, String?>>()
        return (first + second).filter { seen.add(it.title to it.items.firstOrNull()?.id) }
    }

    /**
     * The quick picks ranking from Metrolist's `SongDao.quickPicks`: every seed song contributes its
     * related songs, and a song ordered by how many seeds refer to it, most first. [seedIds] are left
     * out so a quick pick is never a song the listener just played.
     */
    fun rankQuickPicks(relatedBySeed: Map<String, List<SongItem>>, seedIds: Set<String> = relatedBySeed.keys): List<SongItem> {
        val counts = LinkedHashMap<String, Int>()
        val byId = HashMap<String, SongItem>()
        for ((_, related) in relatedBySeed) {
            for (song in related.distinctBy { it.id }) {
                if (song.id in seedIds) continue
                counts[song.id] = (counts[song.id] ?: 0) + 1
                byId.putIfAbsent(song.id, song)
            }
        }
        // sortedByDescending is stable, so ties keep the order the seeds listed them in.
        return counts.entries.sortedByDescending { it.value }.map { byId.getValue(it.key) }
    }

    /**
     * Metrolist's `classicQuickPicks`: the ranked related songs plus up to 8 forgotten favourites,
     * de-duplicated, shuffled and cut to 20.
     */
    fun classicQuickPicks(
        ranked: List<SongItem>,
        forgottenFavorites: List<SongItem>,
        random: kotlin.random.Random = kotlin.random.Random.Default,
    ): List<SongItem> =
        (ranked + forgottenFavorites.take(8)).distinctBy { it.id }.shuffled(random).take(20)

    /**
     * The "Similar to <artist>" row for [artist]: the artist cards of the related-artists shelf on the
     * artist's own page ("Fans might also like"). Null when the page has no such shelf.
     */
    fun similarRow(artist: ArtistItem, page: ArtistPage): YtSimilarRow? {
        val related = page.sections
            .map { section -> section.items.filterIsInstance<ArtistItem>().filter { it.id != artist.id } }
            .filter { it.size >= 3 }
            .maxByOrNull { it.size }
            ?: return null
        return YtSimilarRow(artist, related.distinctBy { it.id })
    }
}

/** Resizes a YouTube / Google artwork URL, port of Metrolist's `GoogleArtworkSizeSuffix` handling. */
object YtArtwork {
    private val googleSize = Regex("=(?:s(\\d+)|w(\\d+)(?:-[^-?#=]+)*-h\\d+)([^?#]*)")

    fun sized(url: String?, sizePx: Int): String? {
        url ?: return null
        val host = url.substringAfter("://", "").substringBefore('/').lowercase()
        if (host.endsWith(".googleusercontent.com") || host.endsWith(".ggpht.com")) {
            return if (googleSize.containsMatchIn(url)) {
                googleSize.replace(url, "=w$sizePx-h$sizePx-l90-rj")
            } else {
                url
            }
        }
        return url
    }
}

/**
 * Overlays the listener's own rows on the page. YouTube's personal shelves win when it sent any
 * (a signed-in page); an anonymous page has none, so the rows built from local listening fill in.
 */
fun YtHomeFeed.withPersonal(personal: YtPersonalRows): YtHomeFeed = copy(
    quickPicks = quickPicks.ifEmpty { personal.quickPicks },
    keepListening = keepListening.ifEmpty { personal.keepListening },
    forgottenFavorites = forgottenFavorites.ifEmpty { personal.forgottenFavorites },
    similar = similar.ifEmpty { personal.similar },
)
