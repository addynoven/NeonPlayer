package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.SongSource
import org.junit.jupiter.api.Test

class SoundCloudSongsTest {
    private val track = SoundCloudTrack("some-artist/my-song", "My Song", "Some Artist", 215_000, "https://soundcloud.com/some-artist/my-song", "https://i1.sndcdn.com/a.jpg")

    @Test
    fun `track becomes a queue ready song`() {
        val song = track.toSong()
        assertThat(song.contentUriString).isEqualTo("soundcloud://some-artist/my-song")
        assertThat(song.path).isEqualTo(song.contentUriString)
        assertThat(song.sourceType).isEqualTo(SongSource.SOUNDCLOUD)
        assertThat(song.duration).isEqualTo(215_000)
        // The mime type is what makes ExoPlayer build an HLS source for this item.
        assertThat(song.mimeType).isEqualTo("application/x-mpegURL")
        assertThat(song.artistId).isEqualTo(SoundCloudIds.artistId("Some Artist"))
        assertThat(song.albumId).isEqualTo(SoundCloudIds.albumId("SoundCloud"))
        assertThat(song.id).isEqualTo(track.songId.toString())
    }

    @Test
    fun `library row id equals the id a playlist stores`() {
        val song = track.toSong()
        // The playlist stores song.id; the library row must be saved under the same number.
        assertThat(SoundCloudIds.songRowId(song.id)).isEqualTo(song.id.toLong())
    }

    @Test
    fun `source type constant follows the uri scheme`() {
        assertThat(com.lostf1sh.pixelplayeross.data.database.SourceType.fromContentUri("soundcloud://a/b"))
            .isEqualTo(com.lostf1sh.pixelplayeross.data.database.SourceType.SOUNDCLOUD)
        assertThat(com.lostf1sh.pixelplayeross.data.database.SourceType.SOUNDCLOUD).isEqualTo(8)
    }
}
