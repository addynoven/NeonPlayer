package com.lostf1sh.pixelplayeross.data.youtube

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class YouTubeRadioControllerTest {

    private class FakeHost(var queue: MutableList<Song> = mutableListOf()) : YouTubeRadioHost {
        var currentIndex = 0
        var repeatOff = true
        var seeded: Song? = null
        override fun queueSongIds() = queue.map { it.id }
        override fun upcomingCount() = queue.size - 1 - currentIndex
        override fun currentUri() = queue.getOrNull(currentIndex)?.contentUriString
        override fun lastQueueUri() = queue.lastOrNull()?.contentUriString
        override fun isRepeatOff() = repeatOff
        override fun playSeed(song: Song, queueName: String) {
            seeded = song
            queue = mutableListOf(song)
            currentIndex = 0
        }
        override suspend fun append(songs: List<Song>) {
            queue.addAll(songs)
        }
    }

    private fun track(id: String) = RadioTrack(id, "t$id", null, listOf(RadioArtist(null, "a")), null, 100L)
    private fun song(id: String) = track(id).toSong()

    private fun TestScope.controller(
        client: YouTubeRadioClient,
        host: FakeHost,
        autoplay: Boolean,
    ) = YouTubeRadioController(client, this, host, autoplayEnabled = { autoplay })

    @Test
    fun `start plays the seed then appends the radio songs without the seed`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        coEvery { client.startRadioQueue("seed", false) } returns
            RadioQueuePage(listOf(track("seed"), track("n1"), track("n2")), emptyList(), "C1")
        val host = FakeHost()
        val c = controller(client, host, autoplay = false)

        c.start(song("seed"))
        advanceUntilIdle()

        assertThat(host.seeded?.contentUriString).isEqualTo("youtube://seed")
        assertThat(host.queue.map { it.contentUriString })
            .containsExactly("youtube://seed", "youtube://n1", "youtube://n2")
        assertThat(host.queue.map { it.id }.distinct()).hasSize(3)
    }

    @Test
    fun `autoplay does nothing while the setting is off`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        val host = FakeHost(mutableListOf(song("a")))
        controller(client, host, autoplay = false).onTrackChanged()
        advanceUntilIdle()
        assertThat(host.queue).hasSize(1)
    }

    @Test
    fun `autoplay refills a nearly finished queue from its last song`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        coEvery { client.startRadioQueue("a", false) } returns
            RadioQueuePage(listOf(track("a"), track("x"), track("y")), emptyList(), null)
        val host = FakeHost(mutableListOf(song("a")))
        controller(client, host, autoplay = true).onTrackChanged()
        advanceUntilIdle()
        assertThat(host.queue.map { it.contentUriString }).containsExactly("youtube://a", "youtube://x", "youtube://y")
    }

    @Test
    fun `autoplay leaves a long queue and a repeating queue alone`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        val long = FakeHost(MutableList(6) { song("s$it") })
        controller(client, long, autoplay = true).onTrackChanged()
        val repeating = FakeHost(mutableListOf(song("a"))).apply { repeatOff = false }
        controller(client, repeating, autoplay = true).onTrackChanged()
        advanceUntilIdle()
        assertThat(long.queue).hasSize(6)
        assertThat(repeating.queue).hasSize(1)
    }

    @Test
    fun `autoplay ignores local songs`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        val local = song("a").copy(contentUriString = "content://media/1")
        val host = FakeHost(mutableListOf(local))
        controller(client, host, autoplay = true).onTrackChanged()
        advanceUntilIdle()
        assertThat(host.queue).hasSize(1)
    }

    @Test
    fun `a running radio refills from its continuation even with autoplay off`() = runTest(StandardTestDispatcher()) {
        val client = mockk<YouTubeRadioClient>()
        coEvery { client.startRadioQueue("seed", false) } returns
            RadioQueuePage(listOf(track("n1")), emptyList(), "C1")
        coEvery { client.continueRadioQueue("C1") } returns RadioQueuePage(listOf(track("n2")), emptyList(), null)
        val host = FakeHost()
        val c = controller(client, host, autoplay = false)
        c.start(song("seed"))
        advanceUntilIdle()
        host.currentIndex = host.queue.lastIndex // reached n1, the end of the queue
        c.onTrackChanged()
        advanceUntilIdle()
        assertThat(host.queue.map { it.contentUriString }).containsExactly("youtube://seed", "youtube://n1", "youtube://n2")
    }
}
