package com.lostf1sh.pixelplayeross.data.playlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportedPlaylistSourcesTest {

    @Test
    fun `only YouTube and Spotify import sources count as imported`() {
        assertTrue(ImportedPlaylistSources.isImported(ImportedPlaylistSources.YOUTUBE))
        assertTrue(ImportedPlaylistSources.isImported(ImportedPlaylistSources.SPOTIFY))
        assertFalse(ImportedPlaylistSources.isImported("LOCAL"))
        assertFalse(ImportedPlaylistSources.isImported("NAVIDROME"))
        assertFalse(ImportedPlaylistSources.isImported("youtube"))
    }

    @Test
    fun `the stored source strings match the enum names used when creating playlists`() {
        assertEquals(PlaylistImportSource.YOUTUBE.name, ImportedPlaylistSources.YOUTUBE)
        assertEquals(PlaylistImportSource.SPOTIFY.name, ImportedPlaylistSources.SPOTIFY)
    }
}
