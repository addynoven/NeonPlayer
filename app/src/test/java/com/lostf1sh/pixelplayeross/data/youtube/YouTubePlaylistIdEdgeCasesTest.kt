package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** Pasted-link shapes beyond the basics covered by [YouTubePlaylistIdTest]. */
class YouTubePlaylistIdEdgeCasesTest {

    @Test
    fun `tracking parameters after the list id are ignored`() {
        assertThat(extractYouTubePlaylistId("https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D&si=abc123"))
            .isEqualTo("PLAFA884C3B5DC349D")
    }

    @Test
    fun `a url fragment is not part of the id`() {
        assertThat(extractYouTubePlaylistId("https://www.youtube.com/playlist?list=PLAFA884C3B5DC349D#top"))
            .isEqualTo("PLAFA884C3B5DC349D")
    }

    @Test
    fun `mix and uploads ids are accepted`() {
        assertThat(extractYouTubePlaylistId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ"))
            .isEqualTo("RDAMVMdQw4w9WgXcQ")
        assertThat(extractYouTubePlaylistId("https://www.youtube.com/playlist?list=UUAFA884C3B5DC349D"))
            .isEqualTo("UUAFA884C3B5DC349D")
    }

    @Test
    fun `an id that is too short for a playlist is rejected`() {
        assertThat(extractYouTubePlaylistId("https://www.youtube.com/playlist?list=PL123")).isNull()
    }

    @Test
    fun `an empty list parameter is rejected instead of searching the url text`() {
        assertThat(extractYouTubePlaylistId("https://www.youtube.com/playlist?list=")).isNull()
    }

    @Test
    fun `an unknown id prefix is rejected`() {
        assertThat(extractYouTubePlaylistId("XYPLAFA884C3B5DC349D")).isNull()
    }
}
