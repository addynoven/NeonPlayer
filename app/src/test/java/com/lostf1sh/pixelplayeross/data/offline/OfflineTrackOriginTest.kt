package com.lostf1sh.pixelplayeross.data.offline

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class OfflineTrackOriginTest {

    @Test
    fun `storage values are the strings already written to the database`() {
        assertThat(OfflineTrackOrigin.USER.storageValue).isEqualTo("user")
        assertThat(OfflineTrackOrigin.FAVORITE.storageValue).isEqualTo("favorite")
        assertThat(OfflineTrackOrigin.RECENT.storageValue).isEqualTo("recent")
    }

    @Test
    fun `every origin survives a storage round trip`() {
        OfflineTrackOrigin.entries.forEach { origin ->
            assertThat(OfflineTrackOrigin.fromStorage(origin.storageValue)).isEqualTo(origin)
        }
    }

    @Test
    fun `unknown or missing values fall back to USER so a copy is never evicted by accident`() {
        assertThat(OfflineTrackOrigin.fromStorage(null)).isEqualTo(OfflineTrackOrigin.USER)
        assertThat(OfflineTrackOrigin.fromStorage("")).isEqualTo(OfflineTrackOrigin.USER)
        assertThat(OfflineTrackOrigin.fromStorage("pinned")).isEqualTo(OfflineTrackOrigin.USER)
    }
}
