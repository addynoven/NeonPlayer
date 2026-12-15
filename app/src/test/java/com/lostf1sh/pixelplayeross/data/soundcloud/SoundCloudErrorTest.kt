package com.lostf1sh.pixelplayeross.data.soundcloud

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import java.io.IOException
import java.net.SocketTimeoutException

class SoundCloudErrorTest {

    @Test
    fun `go plus maps before generic unavailable`() {
        val e = SoundCloudError.from(SoundCloudGoPlusContentException())
        assertThat(e).isInstanceOf(SoundCloudError.GoPlusOnly::class.java)
        assertThat(e.isPermanentlyUnavailable).isTrue()
    }

    @Test
    fun `geo blocked and not found`() {
        assertThat(SoundCloudError.from(GeographicRestrictionException("blocked")))
            .isInstanceOf(SoundCloudError.GeoBlocked::class.java)
        assertThat(SoundCloudError.from(ContentNotAvailableException("gone")))
            .isInstanceOf(SoundCloudError.NotFound::class.java)
    }

    @Test
    fun `io errors are retryable network errors`() {
        val e = SoundCloudError.from(SocketTimeoutException("slow"))
        assertThat(e).isInstanceOf(SoundCloudError.Network::class.java)
        assertThat(e.isPermanentlyUnavailable).isFalse()
        assertThat(SoundCloudError.from(IOException("x"))).isInstanceOf(SoundCloudError.Network::class.java)
    }

    @Test
    fun `anything else is unknown and an existing error passes through`() {
        assertThat(SoundCloudError.from(ParsingException("bad json")))
            .isInstanceOf(SoundCloudError.Unknown::class.java)
        val noStream = SoundCloudError.NoStream()
        assertThat(SoundCloudError.from(noStream)).isSameInstanceAs(noStream)
    }
}
