# SoundCloud support: plan

**Status.** Phase 0 (foundation, PR 36) and **phase 1 (playback, library rows, search, import by
link) are done** and wait for a build and a device test. **Phase 2 is next: Spotify fallback and
offline downloads** (steps 4 and 5 below). Steps 1 to 3 below describe what phase 1 did.

## Playback is HLS (changed after the first phone test)

SoundCloud no longer offers progressive MP3 for most tracks, only HLS. So: `chooseSoundCloudStream`
prefers HLS (mp3/aac, never Ogg Opus, which media3's HLS source cannot play) and keeps progressive only
as a fallback. `Song.mimeType` for SoundCloud is `application/x-mpegURL`, which makes `DefaultMediaSourceFactory`
build an `HlsMediaSource` for the item before any network call (restored queue items get the same type through
one hook in `MusicService`). The engine hands ExoPlayer the playlist URL directly (the local relay is not used
for HLS); seeking is native. New dependency: `androidx.media3:media3-exoplayer-hls` (same version as the other
media3 libraries). A track with no HLS stream is treated as unavailable in the player and in imports.

## Search mix (after the phone tests)

On the existing chips only. Online songs and playlists from SoundCloud and YouTube are interleaved by
`SearchSourceMix`: the first item is always SoundCloud, then runs of 1 to 3 alternate (a run never has the same
length as the one before, so no fixed rhythm), never more than 3 of one source in a row while both have items,
seeded by the query so the order is stable. One source empty: the other fills the list. Library songs that were
saved from YouTube or SoundCloud join their source's side of the mix (otherwise a library full of YouTube rows
led the list); local files and other library rows stay first. SoundCloud playlists are shown as the YouTube
playlist cards with ids `sc~user~name`; `YouTubeMusicRepository.fetchPlaylist` asks `SoundCloudPlaylistBridge`
first. Albums and Artists chips: no online mix, because the app has no YouTube album/artist search and SoundCloud
albums are playlists (they appear under Playlists); SoundCloud users could be searched but there is no artist
page for them.

## Phase 1: what was wired (and where the hooks are)

| Area | New (ours) | Upstream hook, all marked `// NEON:` |
| --- | --- | --- |
| Playback | `SoundCloudStreamProxy` (local relay `/soundcloud/artist~track`, range requests, expired-URL re-resolve through the base class), `SoundCloudUnavailableTracker`, `SoundCloudPlaybackNotices` | `DualPlayerEngine` (constructor param, the two scheme sets, two `when` branches), `MusicService.onPlayerError` (one line: toast why a track was skipped, once) |
| Library rows | `SoundCloudSongs.kt` (`toSong`, `SoundCloudLibrary.saveSongs`, row id via `songRowId`) | `SourceType.SOUNDCLOUD = 8` and two mappings in `SongEntity.kt`, `SongSource.SOUNDCLOUD`, `SourceBadge` |
| Search | `searchSoundCloudSongs` | `SearchStateHolder`: one constructor param, one parallel `async`, one `+` line. SoundCloud songs join YouTube results; the song row shows the badge |
| Import | `SoundCloudPlaylistImporter`, `SoundCloudUnavailableSummary`, `strings_soundcloud.xml` | `PlaylistLinkDetector` (one branch), `PlaylistImportSource.SOUNDCLOUD`, `PlaylistImportRepository.importSoundCloud`, controller branch, dialog label/error/summary lines |

Behaviour notes:
- A Go+ (SNIP), blocked, deleted or HLS-only track makes the proxy answer 404, the player errors that item and
  the existing `onPlayerError` skips to the next one; a toast says why, once per track. The tracker remembers
  permanent failures for the run so they are not looked up again.
- Import probes every track once (3 at a time, max 200 tracks). Unplayable ones are left out of the playlist and
  listed in the summary with the reason; a network failure on a probe keeps the track.
- `on.soundcloud.com/<code>` links are expanded with a HEAD request (OkHttp) and must land on a `/sets/` link.
- Not done in phase 1: offline download of SoundCloud tracks (`CloudOfflineRepository.providerFor` and the
  worker still ignore the scheme, so a SoundCloud song just has no download option that works), Spotify
  fallback, HLS-only tracks, Library tab filtering by source.


Step 1 (this PR) is the foundation: our own package `pp/data/soundcloud/`, no UI, no upstream
file edited. `pp/` is `app/src/main/java/com/lostf1sh/pixelplayeross/`. Everything below keeps
the additive-only rule: upstream edits are one-line `// NEON:` hooks.

## What step 1 ships

| File | What |
| --- | --- |
| `SoundCloudRepository.kt` | `searchTracks`, `fetchPlaylist(url)`, `resolveStream(ref/uri/link)`. All return `Result`, failures are `SoundCloudError`. Hilt-injected like `YouTubeMusicRepository`. |
| `SoundCloudSource.kt` | The blocking NewPipe calls behind an interface (fakeable). |
| `SoundCloudIds.kt` | `soundcloud://artist/track` URI, permalink parsing, synthetic row ids, proxy id. |
| `SoundCloudError.kt` | `GoPlusOnly`, `GeoBlocked`, `NotFound`, `Network`, `InvalidLink`, `NoStream`, `Unknown`. |
| `SoundCloudModels.kt` | `SoundCloudTrack`, `SoundCloudPlaylist`, and `chooseSoundCloudStream`. |

NewPipe: `NewPipe.init(downloader)` is process-global. The YouTube repository already inits it with
`YouTubeDownloaderImpl`; `SoundCloudRepository` does the same with the same singleton (calling it twice
is harmless), then uses `ServiceList.SoundCloud`.

## How YouTube is wired today (the pattern to copy)

1. `YouTubeMusicRepository.mapStreamInfoToSong` builds a `Song` with `contentUriString = "youtube://<videoId>"`,
   `sourceType = SongSource.YOUTUBE`, and ids from `YouTubeIds`.
2. `saveSongsToLibrary` writes `SongEntity` rows (`sourceType = SourceType.YOUTUBE`) plus parent
   artist/album rows (foreign keys).
3. Playback: `DualPlayerEngine` resolves the scheme. `CLOUD_PROXY_SCHEMES` / `REMOTE_MEDIA_SCHEMES`
   (line ~276), `resolveReadyCloudProxyUri` (~1300) and the `resolveRemote` `when` (~1505) map the
   scheme to a `CloudStreamProxy` subclass (`YouTubeStreamProxy`). The proxy runs a local Ktor server
   `http://127.0.0.1:<port>/youtube/<id>?t=<token>`; the player gets that URL, the proxy resolves the real
   stream URL lazily (`resolveStreamUrl`), caches it, and relays ranges.
4. Offline: `CloudOfflineRepository.providerFor` maps the scheme to a provider string;
   `CloudTrackDownloadWorker` (~441) has a `when(provider)` that builds a `DownloadSource`
   (url, headers, allowed host, `ranged`).
5. Labels: `SongEntity` `SourceType` / `fromContentUri` / `toSong`, `SongSource` enum, `SourceBadge`,
   `CloudDownloadsScreen` provider label, `LyricsRepositoryImpl` cloud scheme list.

## The `soundcloud://` scheme

### Id scheme

- Track ref: permalink path `artist/track`, lower case. URI `soundcloud://artist/track`, permalink
  `https://soundcloud.com/artist/track`. It is stable and is the only thing search, playlists and pasted links all
  share (NewPipe's `StreamInfoItem` does not expose the numeric track id).
- Song row id: `16_000_000_000_000 + fnv1a64(ref) mod 1e12`; artist `17e12 + ...`, album `18e12 + ...`.
  Existing bands: YouTube 7e12 to 8e12, Navidrome 9e12 to 12e12, Jellyfin 12e12 to 15e12. So 16e12 and up cannot
  collide. FNV-1a 64 instead of `String.hashCode()` so a large library does not hit the 32-bit birthday limit.
  (Side note: `YouTubeIds` offsets are 1e11 apart but the hash range is 1e12, so its bands overlap each
  other. Not ours, not changed; worth knowing if a YouTube artist id ever equals a YouTube song id.)
- Proxy route id: `artist~track` (a `/` cannot sit in one route segment; `~` never occurs in a permalink segment).
  `SoundCloudIds.proxyIdOf` / `refOfProxyId`.

### Hook points (all tiny, none done in step 1)

Hooks are one line unless noted. Doing the engine part is about 8 touched lines in
`DualPlayerEngine.kt`, which is why step 1 left it alone: it should be reviewed on its own.

| Upstream file | NEON hook |
| --- | --- |
| `data/database/SongEntity.kt` | `SourceType.SOUNDCLOUD = 8`; `fromContentUri`: `uri.startsWith("soundcloud://") -> SOUNDCLOUD`; `toSong` mapping line. |
| `data/model/SongSource.kt` | add `SOUNDCLOUD` to the enum (`requiresNetwork` already true). |
| `presentation/components/SourceBadge.kt`, `res/values/strings` | badge label (new string in our own `strings_soundcloud.xml`). |
| `data/service/player/DualPlayerEngine.kt` | constructor param `soundcloudStreamProxy`; add `"soundcloud"` to `REMOTE_MEDIA_SCHEMES` and `CLOUD_PROXY_SCHEMES`; one `"soundcloud" -> ...` branch in `resolveReadyCloudProxyUri`; one in `resolveRemote`; the async resolver (`ensureReady`, `warmUpStreamUrl`, `resolve`) can live in our own extension file so the engine only calls it. |
| `data/service/player/CloudPlaybackUriResolver.kt` | `CANONICAL_CLOUD_SCHEMES` only holds navidrome/jellyfin (YouTube is not in it); SoundCloud follows YouTube and needs no change. Verify when wiring. |
| `data/offline/CloudOfflineRepository.kt` | `providerFor`: `"soundcloud" -> "soundcloud"`. |
| `data/worker/CloudTrackDownloadWorker.kt` | one `"soundcloud" ->` branch calling a helper in our package that returns the `DownloadSource` (progressive URL, no `ranged`). Tag writing at line 110 is YouTube/m4a only; SoundCloud progressive is mp3, skip tagging first. |
| `presentation/screens/CloudDownloadsScreen.kt` | provider label. |
| `data/repository/LyricsRepositoryImpl.kt` | add `"soundcloud"` to the cloud list at line 150. |

New files for the engine side (ours): `data/soundcloud/SoundCloudStreamProxy.kt` (a `CloudStreamProxy<String>`:
`uriScheme = "soundcloud"`, `routePath = "/soundcloud/{ref}"`, `parseRouteParam = refOfProxyId`,
`resolveStreamUrl = repository.resolveStream(ref).getOrNull()?.url`, `isBoundedOnlyUrl = false`,
allowed hosts `sndcdn.com`, `soundcloud.com`), plus the Hilt `@Singleton` it needs.
`CloudStreamSecurity` (host allow-list and `isSafeRemoteStreamUrl`) should be checked: the proxy passes
`allowedHostSuffixes`, so no edit is expected.

### Which stream, and why

`chooseSoundCloudStream`: **progressive first, HLS only as fallback**, highest bitrate inside each group.
SoundCloud progressive is one plain mp3 (128 kbit/s) that answers range requests, so seeking is instant,
our proxy can relay it like Navidrome, and the downloader can save it with a plain GET. HLS (opus/aac
segments, sometimes higher bitrate) needs a separate HLS media source and cannot be saved as one file. We
give up a little quality for correctness. If no progressive stream exists, HLS is returned with
`delivery = HLS`; step 3 below must decide whether the proxy can serve it or the track is shown unavailable.

### Go+ and blocked tracks

`onFetchPage` in NewPipe 0.26.5 reads `policy`: `ALLOW`/`MONETIZE` stream in full; `SNIP` throws
`SoundCloudGoPlusContentException` (30 s preview only); `BLOCK` throws `GeographicRestrictionException`.
We map these to `SoundCloudError.GoPlusOnly` / `GeoBlocked` (`isPermanentlyUnavailable = true`). Surfacing:

- Search and playlists list the track normally (the extractor does not tell us the policy from a list item).
- On tap or prefetch the repository returns the typed failure; the UI shows "Not available (SoundCloud
  Go+)" or "Blocked in your country", greys the row and remembers it for the session (a small in-memory
  `Map<ref, SoundCloudError>`), and the queue skips to the next track. Never throw to the player.
- Inside the proxy a failure returns no stream URL, exactly as YouTube does today, so the player errors
  that one item and the existing skip logic moves on.
- `Network` is not permanent: offer retry. `NotFound` also covers private tracks.

## Next steps (each its own small PR)

1. **Wire playback** (engine + proxy + `SourceType` hooks above, plus `SoundCloudTrack.toSong` and
   `saveSongsToLibrary`). Add a throw-away debug entry (or a unit test) to play one free track.
2. **Search UI**: a SoundCloud tab/section next to YouTube in `SearchScreen`/`SearchStateHolder`, rows with
   unavailable state, `SourceBadge`. Calls `searchTracks`.
3. **Playlist import**: add a SoundCloud branch in the import flow (needs `PlaylistLinkDetector`,
   `PlaylistImportDialog`; wait until the open PRs there are merged). No matching needed, tracks carry audio.
   Unplayable (Go+) tracks are imported but flagged.
4. **Download**: worker branch + `providerFor`, mp3 tagging, file extension from the stream.
5. **Spotify fallback**: when `SpotifyTrackMatcher` finds no YouTube match, call `searchTracks("artist title")`
   and accept a result using the same title/artist/duration rules; only offer free tracks (verify with
   `resolveStream` lazily, not for every candidate).
6. **Lyrics / metadata**: low priority; SoundCloud has no album, use the uploader as artist and "SoundCloud"
   as album (as YouTube uses "YouTube Music").

## Not verifiable without a device

- Real playback of a free track (the stream URL, mp3 progressive via the proxy, seeking).
- A Go+ track and a geo-blocked track: the mapping is unit-tested with the real exception classes, but the
  live `policy` handling and the extractor's behaviour against SoundCloud today are not.
- That a `client_id` is obtained by the extractor from SoundCloud's site at runtime (NewPipe scrapes it) and
  keeps working through our shared OkHttp downloader.
- Search ranking and playlist paging on real data; whether `StreamInfoItem.getUrl()` is always a plain
  permalink (the mapper drops items it cannot parse and counts them in `skippedCount`).
