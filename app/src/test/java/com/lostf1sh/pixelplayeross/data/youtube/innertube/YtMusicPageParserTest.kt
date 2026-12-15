package com.lostf1sh.pixelplayeross.data.youtube.innertube

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test

/**
 * The fixtures in `src/test/resources/ytmusic` are real anonymous WEB_REMIX responses from
 * music.youtube.com (captured 2026-12-15, long lists cut to a few entries, tracking data removed).
 */
class YtMusicPageParserTest {

    private fun fixture(name: String): JsonObject {
        val text = checkNotNull(javaClass.classLoader!!.getResource("ytmusic/$name")) { "missing fixture $name" }.readText()
        return Json.parseToJsonElement(text) as JsonObject
    }

    @Test
    fun `home page parses chips, shelves and the continuation token`() {
        val page = PageParser.browsePage(fixture("home.json"))

        assertThat(page.chips.map { it.title }).containsAtLeast("Romance", "Relax", "Workout")
        assertThat(page.chips.first { it.title == "Relax" }.id).isEqualTo("FEmusic_home")
        assertThat(page.chips.first { it.title == "Relax" }.params).isNotEmpty()
        assertThat(page.sections.map { it.title }).containsExactly("Cosy season🧣", "Old School Romance").inOrder()
        page.sections.forEach { section ->
            assertThat(section.items).isNotEmpty()
            section.items.forEach { item ->
                assertThat(item.id).isNotEmpty()
                assertThat(item.title).isNotEmpty()
            }
        }
        assertThat(page.continuation).isNotNull()
        assertThat(page.continuation!!.token).isNotEmpty()
    }

    @Test
    fun `home continuation gives new releases as albums and keeps playlist shelves out of moods`() {
        val page = PageParser.browsePage(fixture("home_continuation.json"))
        val feed = YtHomeSections.classify(page.sections, continuation = page.continuation)

        assertThat(feed.newReleases).hasSize(4)
        assertThat(feed.newReleases.all { it.id.startsWith("MPREb") }).isTrue()
        // "Featured playlists for you" links to the moods page but holds playlists, not mood buttons.
        assertThat(feed.moodsAndGenres).isEmpty()
        assertThat(feed.sections.map { it.title }).contains("Featured playlists for you")
    }

    @Test
    fun `explore page gives moods and genres with their colour and params, and new releases`() {
        val page = PageParser.browsePage(fixture("explore.json"))
        val feed = YtHomeSections.classify(page.sections)

        assertThat(feed.moodsAndGenres).isNotEmpty()
        feed.moodsAndGenres.forEach {
            assertThat(it.id).isEqualTo("FEmusic_moods_and_genres_category")
            assertThat(it.params).isNotEmpty()
            assertThat(it.title).isNotEmpty()
        }
        assertThat(feed.moodsAndGenres.mapNotNull { it.color }).isNotEmpty()
        assertThat(feed.newReleases).isNotEmpty()
        assertThat(feed.newReleases.first().artists).isNotEmpty()
    }

    @Test
    fun `moods page lists mood and genre buttons`() {
        val page = PageParser.browsePage(fixture("moods.json"))

        assertThat(page.sections.map { it.title }).containsExactly("Moods & moments", "Genres").inOrder()
        assertThat(page.sections.flatMap { it.items }.all { it is BrowseLink }).isTrue()
    }

    @Test
    fun `charts page parses the artist chart as artists`() {
        val page = PageParser.browsePage(fixture("charts.json"))

        val topArtists = page.sections.first { it.title == "Top artists" }
        assertThat(topArtists.items.all { it is ArtistItem && it.id.startsWith("UC") }).isTrue()
    }

    @Test
    fun `artist page has the header, top songs and related artists`() {
        val page = checkNotNull(PageParser.artistPage(fixture("artist.json"), "UCptBkLZ6XRxoyn8SkUMc_Iw"))

        assertThat(page.artist.title).isEqualTo("Alka Yagnik")
        assertThat(page.artist.id).isEqualTo("UCptBkLZ6XRxoyn8SkUMc_Iw")
        assertThat(page.sections.map { it.title }).containsAtLeast("Top songs", "Albums", "Singles & EPs", "Fans might also like")
        val songs = page.sections.first { it.title == "Top songs" }.items
        assertThat(songs.all { it is SongItem && it.id.length == 11 }).isTrue()
        // Album cards on the artist's own page leave the artist out; the parser fills it in.
        val albums = page.sections.first { it.title == "Albums" }.items.filterIsInstance<AlbumItem>()
        assertThat(albums).isNotEmpty()
        assertThat(albums.all { it.artists.isNotEmpty() }).isTrue()
    }

    @Test
    fun `similar row comes from the fans might also like shelf and leaves the artist out`() {
        val page = checkNotNull(PageParser.artistPage(fixture("artist.json"), "UCptBkLZ6XRxoyn8SkUMc_Iw"))

        val row = checkNotNull(YtHomeSections.similarRow(page.artist, page))

        assertThat(row.artist.title).isEqualTo("Alka Yagnik")
        assertThat(row.items).hasSize(3)
        assertThat(row.items.all { it is ArtistItem && it.id != page.artist.id }).isTrue()
    }

    @Test
    fun `album page has title, artist, year, type and the track list with video ids`() {
        val page = checkNotNull(PageParser.albumPage(fixture("album.json"), "MPREb_aY4BbIBp8Tl"))

        assertThat(page.album.title).isEqualTo("Sheru Bhai Trance")
        assertThat(page.album.artists.map { it.name }).containsExactly("DeeJay Hemant Raj")
        assertThat(page.album.year).isEqualTo(2026)
        assertThat(page.type).isEqualTo("Single")
        assertThat(page.songs.map { it.id }).containsExactly("NElEoGw2auU")
        assertThat(page.songs.single().title).isEqualTo("Sheru Bhai Trance")
        assertThat(page.songs.single().album?.id).isEqualTo("MPREb_aY4BbIBp8Tl")
    }

    @Test
    fun `watch queue parses the radio with the seed first and linked artists`() {
        val queue = PageParser.watchQueue(fixture("next.json"))

        assertThat(queue.items.items.map { it.id }.take(3)).containsExactly("dQw4w9WgXcQ", "yPYZpwSpKmA", "dCfYh10G1BA").inOrder()
        val seed = queue.items.items.first()
        assertThat(seed.title).isEqualTo("Never Gonna Give You Up")
        assertThat(seed.artists.first().name).isEqualTo("Rick Astley")
        assertThat(seed.artists.first().id).isEqualTo("UCwZEU0wAwIyZb4x5G_KJp2w")
        assertThat(queue.currentIndex).isEqualTo(0)
    }

    @Test
    fun `search with the artist filter returns channel ids`() {
        val page = PageParser.searchPage(fixture("search_artists.json"))

        assertThat(page.items.filterIsInstance<ArtistItem>()).isNotEmpty()
        assertThat(page.items.filterIsInstance<ArtistItem>().all { it.id.startsWith("UC") }).isTrue()
    }

    @Test
    fun `clock text parses to seconds and rejects other text`() {
        assertThat(PageParser.parseClock("3:45")).isEqualTo(225)
        assertThat(PageParser.parseClock("1:02:03")).isEqualTo(3723)
        assertThat(PageParser.parseClock("14M plays")).isNull()
    }
}
