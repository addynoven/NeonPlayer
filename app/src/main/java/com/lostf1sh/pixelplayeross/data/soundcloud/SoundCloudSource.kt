package com.lostf1sh.pixelplayeross.data.soundcloud

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.soundcloud.linkHandler.SoundcloudSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** The blocking extractor calls, behind an interface so the repository can be tested with a fake. */
internal interface SoundCloudSource {
    fun search(query: String): List<SoundCloudTrack>
    fun playlist(url: String, maxItems: Int): SoundCloudPlaylist
    fun audioStreams(trackUrl: String): List<SoundCloudAudioStream>

    /** Default empty so older fakes keep compiling. */
    fun searchPlaylists(query: String): List<SoundCloudPlaylistSummary> = emptyList()
}

/** NewPipeExtractor-backed source. Blocking: call from Dispatchers.IO. Throws extractor exceptions. */
internal class NewPipeSoundCloudSource : SoundCloudSource {
    private val service get() = ServiceList.SoundCloud

    override fun search(query: String): List<SoundCloudTrack> {
        val handler = service.searchQHFactory.fromQuery(
            query,
            listOf(SoundcloudSearchQueryHandlerFactory.TRACKS),
            ""
        )
        return SearchInfo.getInfo(service, handler).relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull(::toTrack)
    }

    override fun searchPlaylists(query: String): List<SoundCloudPlaylistSummary> {
        val handler = service.searchQHFactory.fromQuery(
            query,
            listOf(SoundcloudSearchQueryHandlerFactory.PLAYLISTS),
            ""
        )
        return SearchInfo.getInfo(service, handler).relatedItems
            .filterIsInstance<PlaylistInfoItem>()
            .mapNotNull { item ->
                val id = SoundCloudIds.playlistIdOf(item.url) ?: return@mapNotNull null
                SoundCloudPlaylistSummary(
                    id = id,
                    title = item.name?.takeIf { it.isNotBlank() } ?: "SoundCloud playlist",
                    uploader = item.uploaderName,
                    trackCount = item.streamCount.takeIf { it > 0 },
                    thumbnailUrl = item.thumbnails.firstOrNull()?.url
                )
            }
            .distinctBy { it.id }
    }

    override fun playlist(url: String, maxItems: Int): SoundCloudPlaylist {
        val info = PlaylistInfo.getInfo(service, url)
        val tracks = LinkedHashMap<String, SoundCloudTrack>()
        var skipped = 0
        fun add(items: List<StreamInfoItem>) {
            for (item in items) {
                if (tracks.size >= maxItems) return
                val track = toTrack(item)
                if (track == null) skipped++ else tracks.putIfAbsent(track.ref, track)
            }
        }
        add(info.relatedItems.filterIsInstance<StreamInfoItem>())
        var page = info.nextPage
        var pages = 0
        while (page != null && tracks.size < maxItems && pages < MAX_PAGES) {
            val more = PlaylistInfo.getMoreItems(service, url, page)
            add(more.items.filterIsInstance<StreamInfoItem>())
            page = more.nextPage
            pages++
        }
        return SoundCloudPlaylist(
            url = url,
            title = info.name?.takeIf { it.isNotBlank() } ?: "SoundCloud playlist",
            owner = info.uploaderName.orEmpty(),
            thumbnailUrl = info.thumbnails.firstOrNull()?.url,
            tracks = tracks.values.toList(),
            skippedCount = skipped
        )
    }

    override fun audioStreams(trackUrl: String): List<SoundCloudAudioStream> =
        StreamInfo.getInfo(service, trackUrl).audioStreams.mapNotNull { stream ->
            val delivery = when (stream.deliveryMethod) {
                DeliveryMethod.PROGRESSIVE_HTTP -> SoundCloudDelivery.PROGRESSIVE
                DeliveryMethod.HLS -> SoundCloudDelivery.HLS
                else -> return@mapNotNull null
            }
            val url = stream.content?.takeIf { stream.isUrl } ?: return@mapNotNull null
            val opus = stream.format in setOf(MediaFormat.OPUS, MediaFormat.WEBMA_OPUS, MediaFormat.OGG, MediaFormat.WEBMA)
            SoundCloudAudioStream(url, delivery, stream.averageBitrate, isOpus = opus)
        }

    private fun toTrack(item: StreamInfoItem): SoundCloudTrack? {
        val ref = SoundCloudIds.refOfPermalink(item.url) ?: return null
        return SoundCloudTrack(
            ref = ref,
            title = item.name?.takeIf { it.isNotBlank() } ?: "Unknown Title",
            artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
            durationMs = item.duration.coerceAtLeast(0L) * 1000L,
            url = SoundCloudIds.permalinkOf(ref),
            thumbnailUrl = item.thumbnails.firstOrNull()?.url
        )
    }

    private companion object {
        const val MAX_PAGES = 10
    }
}
