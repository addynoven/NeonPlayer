> [!IMPORTANT]
> **NeonPlayer is archived and no longer maintained.**
> Use **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** instead: it is a better, actively developed YouTube Music client for Android, iOS and desktop, with a large community. We decided not to keep building a weaker copy of something that already exists.
> The last release ([v1.25.1](https://github.com/addynoven/NeonPlayer/releases/tag/v1.25.1)) stays available, and the code stays open under GPL-3.0 if you want to fork it.

# NeonPlayer

<p align="center">
  <img src="assets/neonplayer-logo.png" alt="NeonPlayer logo: a ghost wearing headphones" height="160"/>
</p>

NeonPlayer is an Android music player that plays your local files and also streams and
saves music from YouTube Music. It can turn a Spotify or YouTube playlist link into a
playlist in your library. It is built and maintained by
[@addynoven](https://github.com/addynoven) as a GPL-3.0 fork of
[PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS), and it keeps
merging in new upstream releases. It needs Android 11 (API 30) or newer.

## Screenshots

<table>
  <tr>
    <td align="center" valign="top"><img src="docs/screenshots/01-home.png" width="180" alt="Home"/><br/>Home</td>
    <td align="center" valign="top"><img src="docs/screenshots/02-library.png" width="180" alt="Library"/><br/>Library</td>
    <td align="center" valign="top"><img src="docs/screenshots/03-search.png" width="180" alt="Search"/><br/>Search local and YouTube Music</td>
    <td align="center" valign="top"><img src="docs/screenshots/04-player.png" width="180" alt="Player"/><br/>Player</td>
  </tr>
  <tr>
    <td align="center" valign="top"><img src="docs/screenshots/05-import-playlist.png" width="180" alt="Import playlist"/><br/>Import a playlist link</td>
    <td align="center" valign="top"><img src="docs/screenshots/06-settings-library.png" width="180" alt="Library settings"/><br/>Library settings</td>
    <td align="center" valign="top"><img src="docs/screenshots/07-settings-playback.png" width="180" alt="Playback settings"/><br/>Playback settings</td>
    <td></td>
  </tr>
</table>

## Features

### From upstream (PixelPlayerOSS)

| Area | What you get |
| --- | --- |
| Playback | Media3 engine with FFmpeg, gapless playback, crossfade, equalizer |
| Local library | Scanning, albums, artists, genres, folders, favorites, playlists, listening stats, metadata editing |
| Self-hosted servers | Navidrome/Subsonic and Jellyfin: sync, streaming, private offline downloads |
| Lyrics | Embedded, `.lrc` files and LRCLIB |
| Look and feel | Material 3 interface, colors taken from artwork, Glance home-screen widgets |
| Data | Backup and restore, MusicBrainz matching |

### Added by NeonPlayer

| Area | What you get |
| --- | --- |
| YouTube Music | Search YouTube Music and stream results through a local proxy. Search shows local and YouTube results together, and each song has a badge for where it came from |
| YouTube downloads | Save one track, or a whole playlist in one tap, for offline listening. Downloads are tagged with song metadata |
| Offline playlists | An opened YouTube playlist stays readable offline. Songs you play or favourite are kept offline automatically |
| Library History | A History tab lists what you played, newest first. Streamed songs are saved as real library rows |
| Playlist import | Spotify and YouTube playlist links become library playlists (see below) |
| No duplicates | Duplicate YouTube song rows are merged once at app start, and new ones are no longer created |
| Junk-sound filter | Hides WhatsApp and Telegram voice notes and system sounds from the local library. On by default |
| Per-song resume | Long songs and podcasts continue where you left off |
| Incognito mode | Pauses history, stats, scrobbles, resume positions and search history |
| Connectivity | The app no longer needs Android to report a "validated" network, so captive-portal and VPN users are not stuck offline |
| Debug icon | Debug builds have their own orange DEV launcher icon |

## Install

1. Open the [latest release](https://github.com/addynoven/NeonPlayer/releases/latest).
2. Download one APK:
   - `NeonPlayer-<version>-arm64-v8a.apk`: smaller, for any recent 64-bit ARM phone (most phones).
   - `NeonPlayer-<version>-universal.apk`: larger, works on every ABI. Use it if unsure.
3. Open the file and allow installing from your browser or file manager when Android asks.

Releases are signed with the same key, so a new release installs over an old one and keeps
your data. The first launch asks for permission to read your audio files; the app then scans
your library. YouTube features need an internet connection.

## Import a playlist

In the playlist creation dialog, pick **Import playlist** and paste a link. The app detects
the link type and shows "YouTube playlist" or "Spotify playlist" before you tap Import.

- **YouTube or YouTube Music playlist link:** the tracks are loaded and saved as a playlist.
- **Spotify playlist link** (`open.spotify.com/playlist/...`): each track is looked up on
  YouTube and the best match is used. A scoring matcher compares title, artist and duration
  and gives each match a confidence of HIGH, MEDIUM or LOW. The result screen lists the
  matches worth double-checking and the tracks not found, and lets you retry the misses.
  On the maintainer's own test playlist, 100 of 100 tracks matched.

Limits to expect:

- Spotify's public page returns at most 100 tracks. For a longer playlist the app imports
  the first 100 and shows a notice.
- Private playlists cannot be read. Spotify can also refuse a request from some networks;
  the app says so and you can retry later.
- Only metadata comes from Spotify. Audio always plays from YouTube.
- You can cancel a running import; nothing is saved in that case.

## Settings worth knowing

| Setting | Where | Default | Effect |
| --- | --- | --- | --- |
| Hide voice messages and system sounds | Music Management > Filtering | On | Skips WhatsApp and Telegram voice notes, ringtones, alarms and call recordings when scanning local audio |
| Remember position per song | Playback | On | Saves your position every 5 seconds and seeks back when the song starts again. Positions under 5 s, within the last 10 s, or (for songs under 8 minutes) past 90 % are ignored |
| Incognito mode | Playback | Off | Stops recording history, stats, scrobbles, resume positions and search history. Playback is unchanged. An "Incognito" pill shows while on; tap it to turn it off |

## Build from source

You need JDK 21 and the Android SDK (compile and target SDK 37).

```sh
git clone https://github.com/addynoven/NeonPlayer.git
cd NeonPlayer
./gradlew :app:assembleDebug            # one APK per ABI
./gradlew :app:assembleDebug -Ppixelplayer.enableAbiSplits=false   # one universal APK
./gradlew :app:testDebugUnitTest        # unit tests
```

The debug build is a separate app, **NeonPlayer [D]** (application id suffix `.debug`,
orange DEV icon), so it installs next to the release app without touching its data.
The release build keeps the application id `com.theveloper.pixelplay`, which lets existing
installs upgrade in place. Sources stay in the upstream package
`com.lostf1sh.pixelplayeross` to keep merges mechanical.

A full Android build is heavy. Run it on a development machine, not on a shared or
production server.

```text
app/src/main/java/com/lostf1sh/pixelplayeross/
- data/             Room, repositories, preferences, services, workers
                    (ours: data/youtube, spotify, playlist, junk, resume, neon)
- di/               Hilt modules
- presentation/     Compose screens, components, navigation, ViewModels
- ui/               Theme and Glance widgets
- utils/            Shared utilities
baselineprofile/    Macrobenchmark and baseline profile generation
```

[`docs/OUR_CODE.md`](docs/OUR_CODE.md) lists every file we added and every upstream file we
edit. [`docs/CONTRIBUTING-additive.md`](docs/CONTRIBUTING-additive.md) explains the rule for
new code: add new files, and keep edits to upstream files to small marked hooks.

## Release process

Releases are built by GitHub Actions, not by hand.

1. Raise `APP_VERSION_NAME` and `APP_VERSION_CODE` in `gradle.properties` and merge that
   change to `main`.
2. Push a tag named `vX.Y.Z` that matches `APP_VERSION_NAME` (for example `v1.25.0`).
3. The **Release** workflow builds a signed arm64 APK and a signed universal APK, checks
   their signatures and publishes a GitHub release with both attached.

Per-push and per-pull-request CI is frozen on purpose. Only the Release workflow builds
automatically; the debug-build workflow runs only when started by hand. Signing secrets,
manual runs and re-running a release are described in
[`docs/NEON_RELEASE.md`](docs/NEON_RELEASE.md). The latest release is v1.25.0.

## Upstream relationship

| Question | Answer |
| --- | --- |
| Upstream | [`PixelPlayerHQ/PixelPlayerOSS`](https://github.com/PixelPlayerHQ/PixelPlayerOSS), branch `main` |
| How we follow it | `main` is a git descendant of upstream, so new upstream releases are merged in, never re-ported |
| Base of the port | upstream commit `1664e8e63` (2026-11-21) |
| Earlier history | Before the port, NeonPlayer was based on the archived `PixelPlayerHQ/PixelPlayer`; that old tree is kept on the `master` branch as a backup |

Check whether upstream has anything new:

```sh
git fetch oss --prune                 # oss = PixelPlayerHQ/PixelPlayerOSS
git rev-list --count main..oss/main   # commits we are behind
git log --oneline main..oss/main      # what would come in
```

Sync when that count is not zero: merge the weekly `upstream-sync` pull request opened by
`.github/workflows/upstream-sync.yml`, or run it locally:

```sh
./scripts/sync-upstream.sh            # merges into sync/upstream-YYYYmmdd-HHMM
```

Both end with a debug build, the unit tests, and playing one YouTube track past the
one-minute mark. The files both sides edit, the Room schema rule and the NewPipeExtractor
pin are in [`docs/UPSTREAM_SYNC.md`](docs/UPSTREAM_SYNC.md). Read it before resolving a
conflict.

## License and credits

NeonPlayer is distributed under the GNU General Public License v3.0; see [`LICENSE`](LICENSE).
It is a derivative work of PixelPlayerOSS (GPL-3.0) and PixelPlayer, and it ships the
upstream attribution assets unchanged. Third-party notices are in
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) and `app/src/main/assets/licenses/`. If you
distribute a build, you must also make the corresponding source available under the same
license.
