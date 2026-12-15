package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.spotify.SpotifyPlaylistTrack
import kotlinx.coroutines.delay
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

/** The outcome of resolving one Spotify track. [searchFailed] is true only if every search errored. */
data class Resolution(
    val match: SpotifyTrackMatcher.Ranked?,
    val searchFailed: Boolean
)

/**
 * Finds the best candidate for a Spotify track across [sources], tried in order: a later source
 * is only asked when the earlier ones found nothing acceptable. Pure Kotlin, so it is unit tested
 * with fake sources.
 */
class TrackResolver(
    private val sources: List<TrackSearchSource>,
    private val retryDelayMs: Long = 700L
) {
    suspend fun resolve(track: SpotifyPlaylistTrack, relaxed: Boolean): Resolution {
        val queries = if (relaxed) {
            listOf(SpotifyTrackMatcher.retryQuery(track), SpotifyTrackMatcher.dashedQuery(track))
        } else {
            listOf(SpotifyTrackMatcher.primaryQuery(track), SpotifyTrackMatcher.swappedQuery(track))
        }.distinct()

        var attempts = 0
        var failures = 0
        for (source in sources) {
            for (query in queries) {
                attempts++
                val candidates = searchWithRetry(source, query, track)
                if (candidates == null) {
                    failures++
                    continue
                }
                val best = SpotifyTrackMatcher.best(track, candidates)
                for (candidate in candidates) {
                    val score = SpotifyTrackMatcher.score(track, candidate)
                    Timber.d(
                        "Spotify match '%s' | %s | %s q='%s' candidate '%s' / '%s': %s %s",
                        track.title, track.artists.joinToString(), source.name, query,
                        candidate.title, candidate.channel, if (score.accepted) "OK" else "no", score.breakdown
                    )
                }
                Timber.d(
                    "Spotify match '%s': %s q='%s' %d results, %s", track.title, source.name, query,
                    candidates.size, best?.let { "best '${it.candidate.title}' (${it.score.total}, ${it.score.confidence})" } ?: "none accepted"
                )
                if (best != null) return Resolution(best, searchFailed = false)
            }
        }
        // Only blame the search when every search errored; otherwise the sources answered with nothing.
        return Resolution(null, searchFailed = attempts > 0 && failures == attempts)
    }

    /** One search, retried once after a short pause. Null when both attempts failed. */
    private suspend fun searchWithRetry(source: TrackSearchSource, query: String, track: SpotifyPlaylistTrack): List<MatchCandidate>? {
        repeat(2) { attempt ->
            try {
                return source.search(query, track)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "%s search failed (attempt %d) for '%s'", source.name, attempt + 1, query)
                if (attempt == 0) delay(retryDelayMs)
            }
        }
        return null
    }
}
