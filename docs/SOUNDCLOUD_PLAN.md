# SoundCloud support: plan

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
