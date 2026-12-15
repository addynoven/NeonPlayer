package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test

/** Parses answers captured from music.youtube.com `/next` (WEB_REMIX, anonymous, `RDAMVMdQw4w9WgXcQ`). */
class YouTubeRadioParserTest {

    private fun fixture(name: String): JsonObject {
        val text = checkNotNull(javaClass.classLoader?.getResource("youtube/$name")) { "missing fixture $name" }.readText()
        return Json.parseToJsonElement(text) as JsonObject
    }

    @Test
    fun `first page lists the queue songs with artist and duration`() {
        val page = YouTubeRadioParser.parseRadioQueueResponse(fixture("next_radio_first_page.json"))

        assertThat(page.songs.map { it.id }).containsExactly(
            "dQw4w9WgXcQ", "yPYZpwSpKmA", "dCfYh10G1BA", "--6CdAypJsQ", "3D8bmo5Dlwc", "HEXWRTEbj1I"
        ).inOrder()
        val second = page.songs[1]
        assertThat(second.title).isEqualTo("Together Forever (2022 Remaster)")
        assertThat(second.artists.map { it.name }).containsExactly("Rick Astley")
        assertThat(second.artists.single().id).isEqualTo("UCwZEU0wAwIyZb4x5G_KJp2w")
        assertThat(second.durationSec).isEqualTo(204L)
        assertThat(second.thumbnail).startsWith("https://i.ytimg.com/vi/yPYZpwSpKmA/")
    }

    @Test
    fun `first page carries the radio continuation token`() {
        val page = YouTubeRadioParser.parseRadioQueueResponse(fixture("next_radio_first_page.json"))
        assertThat(page.continuation).startsWith("CDISOxILcXdycnBCYzd4V0Ei")
    }

    @Test
    fun `continuation page reads the playlist panel continuation`() {
        val page = YouTubeRadioParser.parseRadioQueueResponse(fixture("next_radio_continuation.json"))
        assertThat(page.songs).hasSize(4)
        assertThat(page.songs.all { it.id.isNotBlank() && it.title.isNotBlank() }).isTrue()
        assertThat(page.continuation).isNotEmpty()
    }

    @Test
    fun `an answer without a queue parses to an empty page`() {
        val page = YouTubeRadioParser.parseRadioQueueResponse(Json.parseToJsonElement("{}") as JsonObject)
        assertThat(page.songs).isEmpty()
        assertThat(page.continuation).isNull()
    }

    @Test
    fun `duration parsing accepts m ss and h mm ss and rejects the rest`() {
        assertThat(YouTubeRadioParser.parseDurationSeconds("3:42")).isEqualTo(222L)
        assertThat(YouTubeRadioParser.parseDurationSeconds("1:02:03")).isEqualTo(3723L)
        assertThat(YouTubeRadioParser.parseDurationSeconds("3.42")).isEqualTo(222L)
        assertThat(YouTubeRadioParser.parseDurationSeconds("342")).isNull()
        assertThat(YouTubeRadioParser.parseDurationSeconds(null)).isNull()
    }

    @Test
    fun `song mapping uses the youtube uri and stable id`() {
        val track = YouTubeRadioParser.parseRadioQueueResponse(fixture("next_radio_first_page.json")).songs[1]
        val song = track.toSong()
        assertThat(song.contentUriString).isEqualTo("youtube://yPYZpwSpKmA")
        assertThat(song.id).isEqualTo(YouTubeIds.songId("yPYZpwSpKmA").toString())
        assertThat(song.artist).isEqualTo("Rick Astley")
        assertThat(song.duration).isEqualTo(204_000L)
    }
}
