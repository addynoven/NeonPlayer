package com.lostf1sh.pixelplayeross.data.soundcloud

/** A repository whose every call answers "nothing", for tests that only need the dependency. */
internal fun emptySoundCloudRepository(): SoundCloudRepository = SoundCloudRepository(
    source = object : SoundCloudSource {
        override fun search(query: String): List<SoundCloudTrack> = emptyList()
        override fun playlist(url: String, maxItems: Int): SoundCloudPlaylist =
            SoundCloudPlaylist(url, "", "", null, emptyList())
        override fun audioStreams(trackUrl: String): List<SoundCloudAudioStream> = emptyList()
    },
    unavailable = SoundCloudUnavailableTracker(),
    // Not Dispatchers.IO: a real thread is invisible to the test clock, so awaiting it would hang virtual time.
    dispatcher = kotlinx.coroutines.Dispatchers.Unconfined
)
