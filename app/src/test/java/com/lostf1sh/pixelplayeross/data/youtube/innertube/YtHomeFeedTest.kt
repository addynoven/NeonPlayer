package com.lostf1sh.pixelplayeross.data.youtube.innertube

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.SongSource
import com.lostf1sh.pixelplayeross.data.youtube.YouTubeIds
import org.junit.jupiter.api.Test
import kotlin.random.Random

class YtHomeFeedTest {
    private fun song(id: String, vararg artist: String) =
        SongItem(id, "Song $id", "https://i.ytimg.com/$id", artist.map { ArtistRef(it, "UC$it") })

    private fun section(title: String, moreId: String?, vararg items: YTItem) =
        Section(title, items.toList(), more = moreId?.let { BrowseLink(it, title) })

    @Test
    fun `classify sorts shelves by the browse id their more button opens`() {
        val sections = listOf(
            section("Quick picks", "FEmusic_quickpicks", song("a", "X"), song("b", "X")),
            section("Listen again", "FEmusic_listen_again", song("c", "X")),
            section("Forgotten", "FEmusic_forgotten_favorites", song("d", "X")),
            section("New releases", "FEmusic_new_releases_albums", AlbumItem("MPREb_1", "Album", null, emptyList())),
            section("Videos", "FEmusic_new_releases_videos", AlbumItem("MPREb_2", "Video album", null, emptyList())),
            section("Community", "FEmusic_community_playlists", PlaylistItem("VLPL1", "Mix", null)),
            section("Moods", "FEmusic_moods_and_genres", BrowseLink("FEmusic_moods_and_genres_category", "Chill", params = "p")),
            section("Mixed for you", null, song("e", "Y")),
        )

        val feed = YtHomeSections.classify(sections)

        assertThat(feed.quickPicks.map { it.id }).containsExactly("a", "b")
        assertThat(feed.keepListening.map { it.id }).containsExactly("c")
        assertThat(feed.forgottenFavorites.map { it.id }).containsExactly("d")
        // New releases excludes the "_videos" shelf, as Metrolist does; that shelf stays generic.
        assertThat(feed.newReleases.map { it.id }).containsExactly("MPREb_1")
        assertThat(feed.communityPlaylists.map { it.id }).containsExactly("VLPL1")
        assertThat(feed.moodsAndGenres.map { it.title }).containsExactly("Chill")
        assertThat(feed.sections.map { it.title }).containsExactly("Videos", "Mixed for you").inOrder()
    }

    @Test
    fun `heard in shorts shelf is not quick picks`() {
        val plain = listOf(section("Quick picks", "FEmusic_quickpicks", song("a", "X")))
        val shorts = listOf(section("Heard in Shorts", "FEmusic_quickpicks_shorts", song("a", "X")))

        assertThat(YtHomeSections.classify(plain).quickPicks).hasSize(1)
        assertThat(YtHomeSections.classify(shorts).quickPicks).isEmpty()
    }

    @Test
    fun `similar shelf titled with the artist keeps the artist id from its link`() {
        val feed = YtHomeSections.classify(
            listOf(section("Coldplay", "UCcold", ArtistItem("UCa", "A", null), ArtistItem("UCb", "B", null)))
        )

        assertThat(feed.similar).hasSize(1)
        assertThat(feed.similar.single().artist.id).isEqualTo("UCcold")
        assertThat(feed.similar.single().artist.title).isEqualTo("Coldplay")
        assertThat(feed.sections).isEmpty()
    }

    @Test
    fun `quick picks rank by how many seeds refer to a song and skip the seeds`() {
        val related = linkedMapOf(
            "seed1" to listOf(song("seed2", "A"), song("x", "A"), song("y", "A")),
            "seed2" to listOf(song("y", "A"), song("z", "A"), song("seed1", "A")),
            "seed3" to listOf(song("y", "A"), song("x", "A")),
        )

        val ranked = YtHomeSections.rankQuickPicks(related, seedIds = setOf("seed1", "seed2", "seed3"))

        // y is referred to by 3 seeds, x by 2, z by 1; seeds never appear.
        assertThat(ranked.map { it.id }).containsExactly("y", "x", "z").inOrder()
    }

    @Test
    fun `classic quick picks merge at most 8 forgotten favourites, dedupe and cap at 20`() {
        val ranked = (1..30).map { song("r$it", "A") }
        val forgotten = (1..12).map { song("f$it", "A") } + song("r1", "A")

        val picks = YtHomeSections.classicQuickPicks(ranked, forgotten, Random(7))

        assertThat(picks).hasSize(20)
        assertThat(picks.map { it.id }.toSet()).hasSize(20)
    }

    @Test
    fun `personal rows fill only what the page left empty`() {
        val page = YtHomeFeed(quickPicks = listOf(song("api", "A")))
        val personal = YtPersonalRows(
            quickPicks = listOf(song("local", "A")),
            keepListening = listOf(song("k", "A")),
        )

        val shown = page.withPersonal(personal)

        assertThat(shown.quickPicks.map { it.id }).containsExactly("api")
        assertThat(shown.keepListening.map { it.id }).containsExactly("k")
    }

    @Test
    fun `song maps to a library song with the existing YouTube id, path and source`() {
        val item = SongItem(
            id = "dQw4w9WgXcQ", title = "Never Gonna Give You Up", thumbnail = "https://lh3.googleusercontent.com/abc=w60-h60-l90-rj",
            artists = listOf(ArtistRef("Rick Astley", "UCr")), album = AlbumRef("Whenever You Need Somebody", "MPREb_1"),
            durationSeconds = 213,
        )

        val song = item.toLibrarySong()

        assertThat(song.id).isEqualTo(YouTubeIds.songId("dQw4w9WgXcQ").toString())
        assertThat(song.path).isEqualTo("youtube://dQw4w9WgXcQ")
        assertThat(song.contentUriString).isEqualTo("youtube://dQw4w9WgXcQ")
        assertThat(song.artist).isEqualTo("Rick Astley")
        assertThat(song.album).isEqualTo("Whenever You Need Somebody")
        assertThat(song.duration).isEqualTo(213_000L)
        assertThat(song.sourceType).isEqualTo(SongSource.YOUTUBE)
        assertThat(song.albumArtUriString).isEqualTo("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj")
    }

    @Test
    fun `artwork resize leaves other hosts alone`() {
        assertThat(YtArtwork.sized("https://i.ytimg.com/vi/x/hq720.jpg", 544)).isEqualTo("https://i.ytimg.com/vi/x/hq720.jpg")
        assertThat(YtArtwork.sized(null, 544)).isNull()
        assertThat(YtArtwork.sized("https://yt3.ggpht.com/abc=s88-c-k-c0x00ffffff-no-rj", 544))
            .isEqualTo("https://yt3.ggpht.com/abc=w544-h544-l90-rj")
    }

    @Test
    fun `request context carries the visitor and sends blank locale parts as null`() {
        val ctx = buildYtContext(hl = "en", gl = "", visitorData = "VD").toString()

        assertThat(ctx).contains("\"clientName\":\"WEB_REMIX\"")
        assertThat(ctx).contains("\"visitorData\":\"VD\"")
        assertThat(ctx).contains("\"gl\":null")
        assertThat(acceptLanguageHeader("en", "US")).isEqualTo("en-US,en;q=0.9")
    }

    @Test
    fun `visitor data is read from the landing page`() {
        val html = """<script>ytcfg.set({"VISITOR_DATA":"CgtieU9nMGp2YmI%3D","x":1})</script>"""

        assertThat(parseVisitorData(html)).isEqualTo("CgtieU9nMGp2YmI%3D")
        assertThat(parseVisitorData("<html></html>")).isNull()
    }
}
