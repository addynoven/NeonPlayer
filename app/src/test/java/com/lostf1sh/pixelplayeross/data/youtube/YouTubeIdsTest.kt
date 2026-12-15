package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * YouTube tracks, artists and albums are stored in the same tables as local music, so their
 * synthetic ids must stay in their own bands and must never change between runs: a saved
 * playlist or queue refers to them by number.
 */
class YouTubeIdsTest {

    private val songBandStart = 7_000_000_000_000L
    private val artistBandStart = 7_100_000_000_000L
    private val albumBandStart = 7_200_000_000_000L
    private val bandWidth = 100_000_000_000L

    private fun assertInBand(id: Long, start: Long) {
        assertThat(id).isAtLeast(start)
        assertThat(id).isLessThan(start + bandWidth)
    }

    @Test
    fun `song artist and album ids land in their own bands`() {
        assertInBand(YouTubeIds.songId("dQw4w9WgXcQ"), songBandStart)
        assertInBand(YouTubeIds.artistId("LYRICAL BAM HINDI"), artistBandStart)
        assertInBand(YouTubeIds.albumId("YouTube Music"), albumBandStart)
    }

    @Test
    fun `the same input always yields the same id`() {
        assertThat(YouTubeIds.songId("dQw4w9WgXcQ")).isEqualTo(YouTubeIds.songId("dQw4w9WgXcQ"))
        assertThat(YouTubeIds.artistId("Some Artist")).isEqualTo(YouTubeIds.artistId("Some Artist"))
        assertThat(YouTubeIds.albumId("YouTube Music")).isEqualTo(YouTubeIds.albumId("YouTube Music"))
    }

    @Test
    fun `ids are pinned to the string hash so persisted rows keep matching`() {
        // "abc".hashCode() is specified by the JLS, so this value is fixed across JVMs.
        assertThat(YouTubeIds.songId("abc")).isEqualTo(7_000_000_000_000L + 96_354L)
        assertThat(YouTubeIds.artistId("abc")).isEqualTo(7_100_000_000_000L + 96_354L)
        assertThat(YouTubeIds.albumId("abc")).isEqualTo(7_200_000_000_000L + 96_354L)
    }

    @Test
    fun `the same name in different kinds does not share an id`() {
        assertThat(YouTubeIds.artistId("YouTube Music")).isNotEqualTo(YouTubeIds.albumId("YouTube Music"))
    }

    @Test
    fun `different video ids get different song ids`() {
        assertThat(YouTubeIds.songId("a")).isNotEqualTo(YouTubeIds.songId("b"))
    }

    @Test
    fun `songRowId keeps an id that is already synthetic so playlist ids match saved rows`() {
        val synthetic = YouTubeIds.songId("dQw4w9WgXcQ")
        assertThat(YouTubeIds.songRowId(synthetic.toString())).isEqualTo(synthetic)
    }

    @Test
    fun `songRowId hashes a raw video id`() {
        assertThat(YouTubeIds.songRowId("dQw4w9WgXcQ")).isEqualTo(YouTubeIds.songId("dQw4w9WgXcQ"))
    }

    @Test
    fun `songRowId hashes an all-digit video id outside the song band`() {
        assertThat(YouTubeIds.songRowId("12345678901")).isEqualTo(YouTubeIds.songId("12345678901"))
    }
}
