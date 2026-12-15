# What is ours, and what we edit upstream

NeonPlayer is a fork of PixelPlayerOSS. This file lists every path that differs from the
upstream base `1664e8e63` (2026-11-21): the files and folders that are ours, and the upstream
files we edit. Check it before every upstream merge (see [`UPSTREAM_SYNC.md`](UPSTREAM_SYNC.md)).
The rules for adding code are in [`CONTRIBUTING-additive.md`](CONTRIBUTING-additive.md).

Regenerate the list from git at any time:

```sh
git diff --name-status 1664e8e63 HEAD                 # every changed path
git diff --numstat 1664e8e63 HEAD -- '*.kt'           # lines changed per Kotlin file
git grep -n "NEON:"                                   # hook lines already marked
```

Abbreviations: `pp/` is `app/src/main/java/com/lostf1sh/pixelplayeross/`, and `test/` is
`app/src/test/java/com/lostf1sh/pixelplayeross/`. "Lines" is added+removed at `1664e8e63..HEAD`.

## 1. Ours: new files and folders

Upstream cannot conflict with these, so they are the safest place for new work.

| Path | Why |
| --- | --- |
| `pp/data/youtube/` | YouTube Music client (InnerTube and NewPipeExtractor), search, playlist cache, stream proxy, and the download resolver. |
| `pp/presentation/youtube/` | YouTube dashboard and YouTube playlist screens with their ViewModels. |
| `pp/data/offline/OfflineAutoSaveManager.kt` | Keeps the songs a listener plays or favourites offline on their own, and trims the auto-saved ones. |
| `pp/data/offline/OfflineTrackOrigin.kt` | Enum (`USER`, `FAVORITE`, `RECENT`) for why an offline file exists. `USER` files are never deleted automatically. |
| `pp/data/model/SongSource.kt` | Source enum (local, YouTube, Navidrome, Jellyfin) behind the source badge. |
| `pp/data/database/CloudSongEntities.kt` | Builds the artist and album parent rows that a streamed YouTube song needs (foreign keys). |
| `pp/data/audio/Mp4MetadataWriter.kt` | Writes song tags into downloaded YouTube MP4/M4A files. |
| `pp/presentation/screens/LibraryHistoryTab.kt` | The Library History tab (playback history, newest first). |
| `pp/presentation/components/SourceBadge.kt` | Small badge showing where a song came from. |
| `pp/presentation/components/PlaylistStackCover.kt` | Playlist row cover built from the covers of its tracks. |
| `app/src/main/res/values/strings_library_history.xml` | Strings for the History tab. |
| `app/schemas/com.lostf1sh.pixelplayeross.data.database.PixelPlayerDatabase/7.json` | Room schema export for database version 7 (ours; upstream is on 6). |
| `app/src/main/res/mipmap-*/ic_launcher*.png` | NeonPlayer launcher icons. They replace the upstream `.webp` files, which are deleted (see section 2). |
| `docs/UPSTREAM_SYNC.md`, `docs/OUR_CODE.md`, `docs/CONTRIBUTING-additive.md` | Our sync procedure, this inventory, and the additive-only rules. |
| `scripts/sync-upstream.sh` | Local script that fetches upstream, prints incoming commits and hot files, and merges onto a dated branch. |
| `.github/workflows/build-apk.yml` | Debug APK build, manual runs only (per-push CI frozen 2026-12-15). Needs no upstream secrets. |
| `.github/workflows/upstream-sync.yml` | Weekly merge of upstream into a `sync/upstream` pull request. |
| `test/data/youtube/` (3 files) and `test/presentation/youtube/` (2 files) | Unit tests for our YouTube code. |
| `pp/data/spotify/` | Spotify playlist reader: link and id parsing, Web API and share-page parsing (pure, JVM-tested), and the network fetch with typed errors. Metadata only, no audio. |
| `pp/data/playlist/PlaylistImportRepository.kt`, `pp/data/playlist/SpotifyTrackMatcher.kt`, `pp/data/playlist/PlaylistLinkDetector.kt` | Playlist import (YouTube or Spotify link to a library playlist), the rules that accept a YouTube result for a Spotify track, and the link detector that tells the two apart from a pasted link. New files in an upstream folder. |
| `pp/presentation/playlistimport/` | Import dialog, its controller (runs, cancels, retries), the import mode cards, and the YouTube song picker. |
| `app/src/main/res/values/strings_playlist_import.xml` | Strings for playlist import and the song picker's YouTube mode. |
| `test/data/spotify/SpotifyPlaylistParserTest.kt`, `test/data/playlist/SpotifyTrackMatcherTest.kt`, `test/data/playlist/ImportedPlaylistSourcesTest.kt`, `test/data/playlist/PlaylistLinkDetectorTest.kt`, and `app/src/test/resources/spotify/` | Unit tests for the import, with three saved sample pages. The samples are hand-written from the documented shapes, not captured from Spotify. |
| New test files in upstream test folders: `test/data/audio/Mp4MetadataWriterTest.kt`, `test/data/database/CloudSongEntitiesTest.kt`, `test/data/database/SongEntitySourceTypeTest.kt`, `test/data/offline/CloudOfflineRepositoryTrimTest.kt`, `test/data/offline/OfflineAutoSaveManagerTest.kt`, `test/data/worker/CloudDownloadRetryTest.kt`, `test/data/worker/ContentRangeTest.kt`, `test/presentation/screens/SongStreamLoadingTest.kt`, `test/presentation/viewmodel/PlaylistCoversMemoryTest.kt` | Tests for the code above. They sit in upstream folders, but the files are new, so they cannot conflict. |
| `pp/data/neon/NeonSettings.kt` | Our own settings file (SharedPreferences `neon_settings`): junk filter, resume, incognito. Also holds `IncognitoGate`. Loaded by one hook in `PixelPlayerApplication`. |
| `pp/data/junk/JunkSoundFilter.kt`, `test/data/junk/JunkSoundFilterTest.kt` | Built-in ban list (voice notes, system sounds) and the SQL clause appended to the local audio selection. `.nomedia` folders are already skipped by MediaStore. |
| `pp/presentation/neon/NeonSettingsItems.kt`, `app/src/main/res/values/strings_neon_settings.xml` | Our switches in Settings (junk filter in Library, resume and incognito in Playback). |
| `pp/data/resume/` (`SongResume.kt`, `ResumePolicy.kt`, `ResumeTracker.kt`), `test/data/resume/ResumePolicyTest.kt` | Per-song resume: Room table `song_resume` with its DAO and migration 7 to 8, the decision rule and its constants, and the tracker that saves every 5 s and seeks back on song start. |
| `pp/di/NeonModule.kt` | Hilt binding for `SongResumeDao`, so `AppModule.kt` only gets the migration line. |
| `pp/presentation/neon/IncognitoBadge.kt`, `test/data/neon/IncognitoGateTest.kt` | The small "Incognito" pill shown while the mode is on (tap to turn off), and the gate test. |
| `pp/data/shelves/LocalHomeShelves.kt`, `pp/presentation/neon/shelves/` (`NeonLocalShelvesViewModel.kt`, `NeonLocalHomeShelves.kt`), `app/src/main/res/values/strings_neon_shelves.xml`, `test/data/shelves/LocalHomeShelvesTest.kt`, `docs/NOTICE-metrolist.md` | Local Home shelves (Keep listening, Quick picks, Forgotten favorites) ported from Metrolist over our play history and engagement stats. Licence entries in `docs/NOTICE-metrolist.md`. |
||||||| ee8c73816
| `pp/data/youtube/YouTubeRadio*.kt` (Parser, Models, Client, Controller, Songs, Settings), `pp/presentation/neon/NeonRadio.kt`, `pp/presentation/neon/NeonRadioUi.kt`, `app/src/main/res/values/strings_neon_radio.xml`, `docs/NOTICE-metrolist.md`, `test/data/youtube/YouTubeRadio*Test.kt`, `app/src/test/resources/youtube/next_radio_*.json` | YouTube radio ("Start radio" in the song menu) and the autoplay refill, ported from Metrolist (see the notice). The JSON files are real `/next` answers, trimmed. |
||||||| ee8c73816
| `pp/data/lastfm/` (`LastFmApi.kt`, `LastFmProtocol.kt`, `LastFmScrobbler.kt`, `LastFmScrobbleRules.kt`, `PendingScrobbleQueue.kt`, `LastFmAccountStore.kt`, `ScrobbleApiException.kt`), `test/data/lastfm/` | Last.fm scrobbling ported from Metrolist: login (`auth.getMobileSession`), now playing, scrobble, and an offline queue kept in a JSON file (`files/neon_lastfm_pending.json`) so no Room migration is needed. Fed by the `ScrobbleManager` hooks. |
| `pp/data/discord/` (gateway, presence, auth, external assets, controller, `DiscordAuthCallbackActivity.kt`), `test/data/discord/` | Discord Rich Presence ported from Metrolist: OAuth2 PKCE sign-in, gateway over OkHttp, throttled presence. Driven by the `ResumeTracker` player hooks. |
| `pp/presentation/neon/NeonScrobbleAccounts.kt`, `app/src/main/res/values/strings_neon_scrobble.xml` | One Accounts card for Last.fm and Discord (our own Material 3 card, sign-in dialog). |
| `docs/NOTICE-metrolist.md`, `docs/LASTFM_DISCORD_SETUP.md` | Which files are ported from Metrolist (GPL-3.0), and the keys the owner must supply. |
||||||| ee8c73816
| `pp/data/canvas/`, `pp/data/canvas/spotify/` | Canvas (looping artwork video behind the player), ported from Metrolist: Apple Music animated covers, Spotify Canvas, OkHttp wrapper and the repository that tries the sources. See `docs/NOTICE-metrolist.md`. |
| `pp/data/youtube/filter/` | Explicit-only, SFW and hide-AI filters for YouTube search, ported from Metrolist: flag parser, AI blocklist and the filter service. |
| `pp/data/neon/NeonContentSettings.kt` | Switches for Canvas and the YouTube filters (SharedPreferences `neon_content_settings`, all default off). |
| `pp/presentation/neon/NeonCanvasBackdrop.kt`, `pp/presentation/neon/NeonContentSettingsItems.kt`, `app/src/main/res/layout/neon_canvas_player_view.xml`, `app/src/main/res/values/strings_neon_content.xml` | Canvas view (muted looping ExoPlayer on a TextureView) and the four settings switches. |
| `test/data/canvas/`, `test/data/youtube/filter/`, `app/src/test/resources/canvas/`, `app/src/test/resources/youtube/` | Tests for the above with captured Apple Music, Spotify-index and YouTube Music responses. |
| `docs/NOTICE-metrolist.md` | Licence notice listing every file ported from Metrolist. |
||||||| ee8c73816
| `pp/data/youtube/innertube/` (`YtMusicPageParser.kt`, `YtMusicModels.kt`, `YtMusicClient.kt`, `YtHomeFeed.kt`, `YtMusicHomeRepository.kt`, `YtSongMapper.kt`, `NeonHomePrefs.kt`) | Ported Metrolist InnerTube browse client and parsers (anonymous WEB_REMIX): Home with continuations, explore, charts, moods and genres, artist and album pages, radio for quick picks. See `docs/NOTICE-metrolist.md`. |
| `pp/presentation/youtube/home/` (`NeonHomeHost.kt`, `NeonOnlineHomeScreen.kt`, `NeonOnlineHomeComponents.kt`, `NeonYtDetailScreens.kt`, `NeonOnlineHomeViewModel.kt`) | Online Home in our Material 3 style, plus artist, album and browse pages that open inside the host (no new nav routes), and the Online / Library toggle. |
| `app/src/main/res/values/strings_neon_home.xml`, `docs/NOTICE-metrolist.md` | Strings for the online Home; licence notice for Metrolist ports. |
| `test/data/youtube/innertube/` and `app/src/test/resources/ytmusic/` | Parser and ranking tests, with real captured music.youtube.com responses (trimmed). |
||||||| ee8c73816
| `pp/data/network/lyrics/` (`ExternalLyricsProvider.kt`, `BetterLyricsProvider.kt`, `SimpMusicLyricsProvider.kt`, `KuGouLyricsProvider.kt`, `LimusicLyricsProvider.kt`, `NeonExternalLyrics.kt`, `LyricsTranslationClient.kt`, `NeonLyricsTranslator.kt`) | Lyrics sources ported from Metrolist (GPL-3.0, see [`NOTICE-metrolist.md`](NOTICE-metrolist.md)) and lyrics translation. New files in an upstream folder. `NeonExternalLyrics` runs the enabled sources and `NeonLyricsTranslator` adds translation and online romanization to the loaded lyrics. |
| `pp/data/neon/NeonLyricsSettings.kt`, `pp/presentation/neon/NeonLyricsSettingsItems.kt`, `app/src/main/res/values/strings_neon_lyrics.xml` | Lyrics settings: source switches, translation switch, service, target language, online romanization. Same `neon_settings` file as `NeonSettings`. |
| `test/data/network/lyrics/` (`LyricsProvidersTest.kt`, `LyricsTranslationTest.kt`) and `app/src/test/resources/lyrics/` | Tests for the lyrics sources and translation. Samples for BetterLyrics, KuGou, Google Translate and DeepL are captured from the live services. The SimpMusic and Limusic samples are hand-written from Metrolist's parser, because SimpMusic answered 403 and Limusic 404 from the capture machine. |

## 2. Upstream files we edit

These exist upstream and we change them. Keep each change to a hook where possible. "Hot"
marks the files `UPSTREAM_SYNC.md` lists as edited by both sides, so a conflict is expected there.

### Kotlin source

| File (under `pp/`) | Lines | Why |
| --- | --- | --- |
| `data/stream/CloudStreamProxy.kt` | 414 | Shared proxy for cloud schemes. We reworked response streaming for our YouTube path and added retries for stalled googlevideo chunks. Heavy edit. |
| `data/stream/CloudStreamSecurity.kt` | 4 | Lets the `youtube://` scheme through the security check. |
| `data/worker/CloudTrackDownloadWorker.kt` | 375 | Background download worker. We added YouTube downloads and retry handling. Heavy edit. |
| `data/offline/CloudOfflineRepository.kt` | 163 | Offline store. We added YouTube downloads, origin tags and trimming. Heavy edit. |
| `data/service/player/DualPlayerEngine.kt` | 38 | Player engine. Adds the `youtube://` scheme, warm-up and inline re-resolve on cache miss. |
| `data/repository/MusicRepositoryImpl.kt` | 48 | Merges YouTube results into library search and stores streamed songs as library rows. |
| `data/repository/MusicRepository.kt` | 7 | Interface methods for the YouTube and history calls above. |
| `data/repository/LyricsRepositoryImpl.kt` | 10 | Skips embedded-tag reads for proxied schemes, which otherwise fail on the URI. |
| `data/preferences/UserPreferencesRepository.kt` | 56 | Preferences for auto-save offline and YouTube settings. |
| `data/model/Song.kt` | 6 | Adds the source field used by the badge and by the YouTube rows. |
| `data/model/SearchResultItem.kt` | 7 | Adds a YouTube song and playlist result type. |
| `data/model/LibraryTabId.kt` | 3 | Adds the History tab id. |
| `data/database/SongEntity.kt` | 9 | Adds the source type column. |
| `data/database/NavidromeSongEntity.kt` | 4 | Source type mapping for Navidrome rows. |
| `data/database/JellyfinSongEntity.kt` | 4 | Source type mapping for Jellyfin rows. |
| `data/database/OfflineTrackEntity.kt` | 5 | Adds the origin column for offline tracks. |
| `data/database/MusicDao.kt` | 9 | Queries for History and YouTube rows. **Hot** (Room). |
| `data/database/Migrations.kt` | 13 | Room migration 6 to 7. **Hot** (Room). |
| `data/database/PixelPlayerDatabase.kt` | 2 | Room version 6 to 7. **Hot** (Room). Upstream is on 6; never lower it on a merge. |
| `data/jellyfin/JellyfinStreamProxy.kt` | 2 | `upstreamHeaders` now takes the song id, because the shared proxy signature changed for our YouTube path. |
| `di/AppModule.kt` | 8 | Hilt bindings for our YouTube classes. |
| `PixelPlayerApplication.kt` | 7 | Starts the YouTube stream proxy at app startup, so the first tap pays only for resolution. |
| `presentation/navigation/AppNavigation.kt` | 53 | YouTube routes. Also wraps the Home route body in `NeonHomeHost` (online Home switch, marked `// NEON:`). **Hot.** |
| `presentation/navigation/Screen.kt` | 5 | Route objects for the YouTube screens and History. **Hot.** |
| `presentation/screens/AccountsScreen.kt` | 38 | Adds the YouTube Music card that opens the dashboard. |
| `presentation/screens/AboutScreen.kt` | 13 | NeonPlayer attribution and links. **Hot.** |
| `presentation/screens/LibraryScreen.kt` | 16 | Adds the History tab to the library. |
| `presentation/screens/LibrarySongsTab.kt` | 6 | Prefetches the top visible rows, so a YouTube tap starts playing sooner. |
| `presentation/screens/LibraryEmptyState.kt` | 6 | Empty state for the History tab. |
| `presentation/screens/LibraryPlaybackAwareSongItem.kt` | 69 | Library row: loading indicator and source badge. |
| `presentation/screens/SearchScreen.kt` | 190 | Shows YouTube songs and playlists in search results. Heavy edit. |
| `data/youtube/YouTubeMusicRepository.kt` (hook) | 6 | NEON: `searchSongs` passes results through `YouTubeContentFilter` (built lazily in the repository so the constructor is unchanged). |
| `presentation/components/player/FullPlayerContent.kt` (hook) | 1 | NEON: one line draws `NeonCanvasBackdrop` behind the full player. |
| `presentation/screens/SettingsCategoryScreen.kt` (hook) | 1 | NEON: one line adds `NeonContentSettingsItems` to the Playback category. |
| `app/build.gradle.kts`, `gradle/libs.versions.toml` (hook) | 1 each | NEON: adds `media3-exoplayer-hls` so Canvas can play Apple Music HLS clips. |
| `presentation/screens/CloudDownloadsScreen.kt` | 164 | Shows YouTube downloads in the downloads screen. Heavy edit. |
| `presentation/viewmodel/PlayerViewModel.kt` | 179 | Plays YouTube tracks and queues YouTube playlists. Heavy edit. |
| `presentation/viewmodel/SearchStateHolder.kt` | 87 | Search state for YouTube results and their loading and error states. |
| `presentation/viewmodel/CloudDownloadsViewModel.kt` | 38 | Feeds YouTube downloads to the downloads screen. |
| `presentation/viewmodel/ConnectivityStateHolder.kt` | 30 | Drops the `NET_CAPABILITY_VALIDATED` requirement, so captive-portal and VPN users count as online. |
| `presentation/viewmodel/ListeningStatsTracker.kt` | 6 | Passes each track the listener sat through to `OfflineAutoSaveManager`, which drives keep-offline. |
| `presentation/viewmodel/StablePlayerState.kt` | 1 | Adds `currentPlaylistId` to the player state. |
| `presentation/components/PlaylistContainer.kt` | 29 | Playlist rows use the bundle cover (`PlaylistStackCover`). |
| `presentation/components/subcomps/EnhancedSongListItem.kt` | 49 | Song row: loading indicator and source badge. |
| `presentation/components/UnifiedPlayerSheetLayers.kt` | 1 | Passes `isBuffering` into the player sheet, for the loading indicator. |
| `presentation/components/UnifiedPlayerSheetShared.kt` | 5 | Hook for the loading indicator in the player sheet. |
| `data/backup/module/PlaylistsModuleHandler.kt` | 3 | Backs up imported YouTube and Spotify playlists: one hook line in the backup filter, one import. |
| `presentation/components/PlaylistCreationDialogs.kt` | 11 | Adds the "Import playlist" entry to the playlist chooser: one parameter and one hook call. |
| `presentation/components/SongPickerBottomSheet.kt` | 24 | YouTube mode in the song picker: a chip, a branch that shows YouTube results, and the favorites chip hidden in that mode. |
| `presentation/screens/LibraryScreen.kt` | 17 | Opens the import dialog from the chooser. |
| `presentation/viewmodel/PlayerViewModel.kt` | 12 | Two functions: YouTube search for the song picker, and saving a picked YouTube song to the library. |
| `presentation/viewmodel/PlaylistViewModel.kt` | 6 | Injects the import repository and creates the import controller. |
| `utils/MediaStoreSelectionUtils.kt` | 6 | NEON hook: the return of `buildLocalAudioSelection` goes through `JunkSoundFilter.apply`. Covers the sync scan, deletion detection and folder counts. |
| `PixelPlayerApplication.kt` | 3 | NEON hook: `NeonSettings.init(this)` in `onCreate`. |
| `presentation/screens/SettingsCategoryScreen.kt` | 2 | NEON hooks: our junk-filter switch (Library > Filtering) and our playback switches. |
| `data/database/PixelPlayerDatabase.kt` | 4 | NEON: registers `SongResumeEntity` and `songResumeDao()`, and bumps the Room version 7 to 8. **Hot** (Room). |
| `di/AppModule.kt` | 1 | NEON: adds `MIGRATION_7_8` (defined in `data/resume/SongResume.kt`) to the migration list. |
| `data/service/MusicService.kt` | 5 | NEON: injects `ResumeTracker` and calls it from `onIsPlayingChanged`, `onMediaItemTransition` and `publishMediaSessionPlayer`. |
| `data/listenbrainz/ScrobbleManager.kt` | 2 | NEON: incognito gate in `onSessionFinalized` and `onPlayingNow`. |
| `data/repository/MusicRepositoryImpl.kt` | 1 | NEON: incognito gate in `addSearchHistoryItem`. |
| `data/repository/LyricsRepositoryImpl.kt` | 5 | NEON: BetterLyrics and SimpMusic run before LRCLIB (hook at the top of `fetchLyricsFromAPI`), KuGou and Limusic after it (the `fetchFromApi` lambda in `getLyrics`). |
| `presentation/viewmodel/LyricsStateHolder.kt` | 3 | NEON: after the lyrics load, `NeonLyricsTranslator.enrich` adds translation and online romanization and publishes the result again. |
| `presentation/screens/LyricsSettingsScreen.kt` | 3 | NEON: one `item` that draws `NeonLyricsSettingsSection()`. |
| `data/neon/NeonSettings.kt` (ours) | 2 | Calls `NeonLyricsSettings.init` and `NeonLyricsTranslator.attach`. |
| `presentation/viewmodel/ListeningStatsTracker.kt` | 1 | NEON: incognito gate on the history and stats write (condition of the `listened >= MIN_SESSION_LISTEN_MS` block). |
| `MainActivity.kt` | 3 | NEON: draws `NeonIncognitoBadge()` over the app content. |
| `presentation/screens/HomeScreen.kt` | 4 | NEON: one `item` at the end of the Home list that shows `NeonLocalHomeShelves`. |
||||||| ee8c73816
| `data/youtube/YouTubeMusicRepository.kt` | 3 | NEON: `radioClient` (one lazy property that builds the `/next` client). |
| `presentation/viewmodel/PlayerViewModel.kt` | 3 | NEON: radio hooks, `NeonRadio.attach` in `init` and `NeonRadio.onTrackChanged()` in `onMediaItemTransition`. |
| `presentation/components/SongInfoBottomSheet.kt` | 1 | NEON: one `item` with the "Start radio" button (YouTube songs only). |
| `presentation/neon/NeonSettingsItems.kt` | 1 | NEON: the autoplay switch, in the playback settings. |
||||||| ee8c73816
| `data/listenbrainz/ScrobbleManager.kt` | 3 | NEON: injects `LastFmScrobbler` and forwards `onPlayingNow` and `onSessionFinalized` to it, after the incognito gate. |
| `data/resume/ResumeTracker.kt` | 3 | NEON: injects `DiscordPresenceController` and calls `onPlayerState(player)` from `onIsPlayingChanged` and `onMediaItemTransition`. |
| `presentation/screens/AccountsScreen.kt` | 1 | NEON: one `item { NeonScrobbleAccountsCard() }` under the YouTube Music card. |
| `app/src/main/AndroidManifest.xml` | 14 | NEON: `DiscordAuthCallbackActivity` with the `neonplayer-auth://discord/callback` redirect filter. |
| `app/build.gradle.kts` | 12 | NEON: reads `LASTFM_API_KEY`, `LASTFM_SECRET`, `DISCORD_APP_ID` (empty by default) into `BuildConfig`. |

### Tests (upstream files we edit)

| File (under `test/`) | Lines | Why |
| --- | --- | --- |
| `data/repository/MusicRepositoryImplTest.kt` | 48 | Covers the YouTube search merge. |
| `data/offline/CloudOfflineRepositoryTest.kt` | 52 | Covers YouTube downloads in the offline store. |
| `presentation/components/PlayerSheetSemanticsTest.kt` | 10 | Follows the player-sheet hook changes. |
| `presentation/viewmodel/CloudDownloadsViewModelTest.kt` | 8 | Follows the downloads ViewModel changes. |
| `presentation/viewmodel/ListeningStatsTrackerTest.kt` | 8 | Follows the stats tracker change. |
| `presentation/viewmodel/PlayerViewModelTest.kt` | 8 | Follows the player ViewModel change. |
| `presentation/viewmodel/SearchStateHolderTest.kt` | 87 | Covers the search state changes. |
| `presentation/viewmodel/SharedStateHolderHandoverTest.kt` | 14 | Follows the shared state changes. |

### Resources, build and configuration

| File | Lines | Why |
| --- | --- | --- |
| `app/src/main/res/values*/strings*.xml` (every locale) | 108 files | Strings for the YouTube and History screens, and a few renamed keys. The non-English files are touched only for these keys. |
| `app/src/main/res/xml/shortcuts.xml` | 6 | NeonPlayer shortcut labels (branding). |
| `app/src/debug/res/values/strings.xml` | 2 | Debug app name (branding). |
| `app/build.gradle.kts` | 7 | Application id `com.theveloper.pixelplay` and namespace for NeonPlayer. **Hot.** |
| `app/proguard-rules.pro` | 12 | Keep rules for NewPipeExtractor, InnerTube protobuf fields and Rhino's java.beans references. |
| `gradle.properties` | 4 | `APP_VERSION_NAME` and `APP_VERSION_CODE` for NeonPlayer. **Hot.** |
| `gradle/libs.versions.toml` | 2 | Pins NewPipeExtractor to `v0.26.5` (the SABR workaround). **Hot.** Read `UPSTREAM_SYNC.md` before taking a newer version. |
| `settings.gradle.kts` | 1 | Repository filter for the `com.github.TeamNewPipe` group (JitPack). |
| `.gitignore` | 3 | Ignores the local `/sdk/` tooling checkout, which holds cookies. |
| `README.md` | 252 | Rewritten for NeonPlayer: feature table, upstream relationship, build steps. |
| `CHANGELOG.md` | 19 | NeonPlayer entries under `[Unreleased]`. PixelPlayerOSS entries are kept unchanged below them. |
| `.github/workflows/alpha-release.yml`, `claude.yml`, `gitlab-mirror.yml`, `nightly-apk.yml`, `pr-build.yml` | deleted | Upstream workflows that need upstream secrets (Play, GitLab mirror, release keystore). A merge that re-adds them must delete them again. |
| `app/src/main/res/mipmap-*/ic_launcher*.webp` | deleted | Replaced by the NeonPlayer `.png` launcher icons in section 1. |

## 3. Playlist import

The Spotify and YouTube playlist import is in section 1 (our files) and the table rows above
(our upstream edits). Its upstream edits are hook lines only, marked `// NEON:`, and the logic lives
in our own files. The import needs no Room change.

## 4. Hook markers

The hook lines in section 2 are not yet marked with `// NEON:`. Marking them is a follow-up
task: once it is done, `git grep -n "NEON:"` lists every hook, and a conflict on a marked line is
easy to find.
