# Code ported from Metrolist

Parts of NeonPlayer are ported from [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(GPL-3.0, the same licence as NeonPlayer). Each ported file keeps Metrolist's original
header and carries the line "Ported from Metrolist (GPL-3.0)". Logic is copied and adapted
to compile here; the UI is NeonPlayer's own.

| NeonPlayer file | Ported from (Metrolist, commit `7e91a90`) | What |
| --- | --- | --- |
| `app/src/main/java/com/lostf1sh/pixelplayeross/data/shelves/LocalHomeShelves.kt` | `shared/.../db/daos/SongDao.kt` (`quickPicks`, `forgottenFavorites`, `mostPlayedSongs`), `shared/.../viewmodels/HomeViewModel.kt` (`classicQuickPicks`, Keep listening = most played, last 30 days, 20 songs), `shared/.../ui/screens/HomeShelfBuilder.kt` (shelf order, de-duplication, minimum of 5 for Keep listening) | Local Home shelves: Keep listening, Quick picks, Forgotten favorites |
||||||| ee8c73816
NeonPlayer ports logic from [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(Copyright (C) Metrolist contributors, GPL-3.0, the same licence as NeonPlayer). Every ported file
keeps a header naming the original files, and says "Ported from Metrolist (GPL-3.0)". Only the logic
is ported; the screens are NeonPlayer's own.

Each worker appends its entries below. Keep every entry on a merge conflict.

## YouTube radio and autoplay

Ported from Metrolist (GPL-3.0). Original files are in `MetrolistGroup/Metrolist` unless noted.

| NeonPlayer file | Metrolist original |
| --- | --- |
| `data/youtube/YouTubeRadioParser.kt` | `shared/.../api/YouTubeRadioParser.kt`, `YouTubeItemParser.kt` (`extractMetadata`), `YouTubeMetadataParsing.kt`, `YouTubeExplicitBadge.kt`, `ContinuationPager.kt` (`findContinuationToken`) |
| `data/youtube/YouTubeRadioModels.kt` | `shared/.../model/RadioQueuePage.kt`, `RadioRecommendationHistory.kt`, `androidApp/.../playback/RadioQueueBootstrap.kt` |
| `data/youtube/YouTubeRadioClient.kt` | `YouTubeRepository.kt` (`startRadio`, `startRadioQueue`, `continueRadioQueue`, `nextResponse`) and `MetrolistGroup/innertubex` (`InnerTube.next`, `NextBody`) |
| `data/youtube/YouTubeRadioController.kt` | Flow of `androidApp/.../playback/AndroidQueueCoordinator.kt` (`playSongRadio`, `bootstrapRecommendations`), reimplemented around our player |
||||||| ee8c73816
NeonPlayer is GPL-3.0, the same licence as [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(GPL-3.0). The files below are ports of Metrolist code (copied logic, adapted to compile here).
Each ported file carries Metrolist's header ("Metrolist Project (C) 2026, Licensed under GPL-3.0")
and a "Ported from Metrolist (GPL-3.0)" line naming its source. UI is not ported: screens use
NeonPlayer's own components and theme.

Ported from Metrolist at commit `7e91a904a9b49ba223d88cac7e2fb50e5caae7ca`.

## Last.fm scrobbling and Discord Rich Presence

| NeonPlayer file (under `app/src/main/java/com/lostf1sh/pixelplayeross/`) | Metrolist source (under `shared/src/commonMain/kotlin/com/metrolist/shared/`) |
| --- | --- |
| `data/lastfm/LastFmApi.kt` | `api/lastfm/LastFM.kt` |
| `data/lastfm/LastFmProtocol.kt` | `api/lastfm/LastFM.kt` (signature, response validation) |
| `data/lastfm/ScrobbleApiException.kt` | `api/ScrobbleApiException.kt`, `api/ScrobbleHttp.kt` |
| `data/lastfm/LastFmScrobbler.kt`, `LastFmScrobbleRules.kt` | `scrobble/ScrobbleManager.kt` |
| `data/lastfm/PendingScrobbleQueue.kt` | `scrobble/PendingScrobbleStore.kt` |
| `data/discord/DiscordGateway.kt` | `discord/DiscordGateway.kt` |
| `data/discord/DiscordPresence.kt` | `discord/DiscordPresence.kt`, `DiscordPlaybackTimestamps.kt`, `DiscordReconnectStrategy.kt` |
| `data/discord/DiscordPresenceSender.kt` | `discord/DiscordPresenceSender.kt` |
| `data/discord/DiscordPresenceController.kt` | `discord/DiscordRpcManager.kt` |
| `data/discord/DiscordAuth.kt` | `discord/DiscordAuth.kt` |
| `data/discord/DiscordExternalAssets.kt` | `discord/DiscordExternalAssets.kt` |
| `data/discord/DiscordSuperProperties.kt` | `discord/DiscordSuperProperties.kt` and its Android actual |
| `data/discord/DiscordTokenStore.kt` | `discord/DiscordTokenStore.kt`, `DiscordAuthSessionStore.kt` |

Metrolist's `lastfm.properties` keys are **not** used.
||||||| ee8c73816
NeonPlayer is GPL-3.0, the same licence as [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(`MetrolistGroup/Metrolist`). Files below were ported from it. Each ported file keeps Metrolist's
copyright header and a "Ported from Metrolist (GPL-3.0)" line. Other workers append their own
entries; keep every entry when resolving merge conflicts.

## Canvas and content filters

| NeonPlayer file (under `app/src/main/java/com/lostf1sh/pixelplayeross/`) | Ported from Metrolist | What changed |
| --- | --- | --- |
| `data/canvas/AppleAnimatedCoverLogic.kt` | `shared/.../api/artwork/AnimatedArtworkService.kt` (naming, explicitness and URL-trust helpers, iTunes models) | `private` became `internal`; ktor `URLBuilder` became `java.net.URI`. |
| `data/canvas/AppleAnimatedCoverClient.kt` | same file (`fetchAnimatedCover`, `resolveCollectionIds`, dev token, AMP `editorialVideo`, HLS variant choice) | ktor became OkHttp; Metrolist `Settings` replaced by device locale and a 720 px cap; disk cache and the artist-artwork half dropped. |
| `data/canvas/spotify/SpotifyCanvasProvider.kt` | `shared/.../api/artwork/DirectCanvasProvider.kt` | ktor became OkHttp; signed-in Spotify import session dropped (anonymous only). |
| `data/canvas/spotify/SpotifyAnonymousClient.kt` | `shared/.../meow/nyx/spotlib/{SpotifyClient,Auth,Config}.kt` | Anonymous token exchange and persisted-query POST only; no sign-in, library or cookie jar. |
| `data/canvas/spotify/SpotifyTotp.kt` | `shared/.../meow/nyx/spotlib/Totp.kt` | Package and name only. |
| `data/youtube/filter/YouTubeContentFlags.kt` | `shared/.../api/YouTubeAiLabel.kt` (`aiMusicLabel`, fields mask) and `YouTubeExplicitBadge.kt` (`MUSIC_EXPLICIT_BADGE`) | One ANDROID_MUSIC `/next` call returns both flags; helpers rewritten for kotlinx JSON. |
| `data/youtube/filter/AiSlopBlocklist.kt` | `shared/.../settings/AiSlopBlocklist.kt` | URL, size limits, parsing and matching kept; network and storage moved to `YouTubeContentFilter`. |
| `data/youtube/filter/YouTubeContentFilter.kt` (`ContentFilterRules`) | `shared/.../settings/BlockedContent.kt` (`SongBlockSnapshot.isBlocked`) | Same explicit-only / hide-explicit / AI rules, applied to NewPipe search results. |

External data and services these features use (not Metrolist code, listed for transparency):

- The AI artist list is the community [AiSList](https://github.com/Override92/AiSList), licensed CC BY-NC 4.0. It is downloaded at run time and never bundled.
- Spotify canvas clips come from public indexes (`regional.canvasstore.slnode.spicylyrics.org`, `canvas.auramusic.site`) that Metrolist also uses.
||||||| ee8c73816
NeonPlayer ports logic from [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(Copyright (C) Metrolist contributors, GPL-3.0, the same licence as NeonPlayer). Every ported file
keeps a header naming the original files, and says "Ported from Metrolist (GPL-3.0)". Only the logic
is ported; the screens are NeonPlayer's own.

Each worker appends its entries below. Keep every entry on a merge conflict.

## Online YouTube Music Home, artist and album pages, "Similar to" rows

Ported from Metrolist (GPL-3.0). The page parser and models come from `MetrolistGroup/innertubex`
(the InnerTube library Metrolist uses); the rest is in `MetrolistGroup/Metrolist` unless noted.
NeonPlayer files are under `app/src/main/java/com/lostf1sh/pixelplayeross/data/youtube/innertube/`.

| NeonPlayer file | Metrolist original | What was kept, what changed |
| --- | --- | --- |
| `YtMusicPageParser.kt` | `innertubex` `pages/PageParser.kt` | Whole file, package name only. Browse, artist, album, playlist, search and watch-queue parsing. |
| `YtMusicModels.kt` | `innertubex` `pages/PageModels.kt` | Whole file, package name only. |
| `YtMusicClient.kt` | `innertubex` `InnerTube.kt` (`browse`, `next`, `ytClient`, `fetchHomepageVisitorData`), `models/YouTubeClient.kt` (`WEB_REMIX`, `toContext`), `models/Context.kt`, `pages/InnerTubePages.kt` | Same WEB_REMIX client, headers, request body and visitor-data bootstrap; anonymous only; OkHttp instead of Ktor. |
| `YtHomeFeed.kt` | `shared/.../viewmodels/HomeViewModel.kt` (`findSectionsByBrowseId`, `findQuickPickSongs`, `newReleasesFrom`, `findMoodsAndGenresByBrowseId`, `findSimilarRecommendations`, `classicQuickPicks`), `model/HomeSectionPolicy.kt`, `db/daos/SongDao.kt` (`quickPicks` ranking), `utils/ArtworkUrl.kt` (size suffix) | Shelf classification by "more" browse id, quick picks ranking by number of referring seeds, shuffle and cap of 20. |
| `YtMusicHomeRepository.kt` | `HomeViewModel.kt` (`loadHomeData`, `loadMoreSections`, explore and charts sections, local keep-listening and forgotten-favourite seeds), `api/YouTubeBrowseOperations.kt` (`getHomePageData`), `api/YouTubeRepository.kt` (`startRadioQueue` mix id `RDAMVM<id>`) | Home + explore + charts merge, continuation paging, personal rows from our `song_engagements` table instead of Metrolist's event table. |
||||||| ee8c73816
NeonPlayer ports logic from [Metrolist](https://github.com/MetrolistGroup/Metrolist), which is
licensed under GPL-3.0, the same licence as NeonPlayer. Each ported file keeps Metrolist's
copyright header and adds the line "Ported from Metrolist (GPL-3.0)". The user interface is
NeonPlayer's own.

Copyright: Metrolist Project (C) 2026, "Licensed under GPL-3.0 | See git history for contributors"
(<https://github.com/MetrolistGroup/Metrolist/graphs/contributors>).

## Lyrics sources and translation

Metrolist paths are under `shared/src/commonMain/kotlin/com/metrolist/shared/api/lyrics/`.

| NeonPlayer file (`app/src/main/java/com/lostf1sh/pixelplayeross/data/network/lyrics/`) | Ported from Metrolist | What was kept, what changed |
| --- | --- | --- |
| `BetterLyricsProvider.kt` | `BetterLyricsProvider.kt` | Request (`s`, `a`, `d`, `al`), the retry without album, and the TTML `lyricOffset` shift. The TTML is read by NeonPlayer's existing `TtmlLyricsParser`, not Metrolist's MLX parser. |
| `SimpMusicLyricsProvider.kt` | `SimpMusicLyricsProvider.kt` | Endpoint, duration filter and closest-track pick, and the "Synced by Noob.exe" credit removal. Output is LRC, not MLX. |
| `KuGouLyricsProvider.kt` | `KuGouLyricsProvider.kt` | Search and download calls, keyword normalisation, duration tolerance, and credit filtering. Added: HTML entity decoding and the credit forms "Lyricsby：" and "Composedby：", both seen in a captured response. |
| `LimusicLyricsProvider.kt` | `LimusicLyricsProvider.kt` | Endpoint, response model and validation. Lines and word timings are written as enhanced LRC. Romanized words are not carried over, because NeonPlayer romanizes on its own. |
| `ExternalLyricsProvider.kt` | `LyricsClient.kt`, `LyricsResponse.kt` | Provider interface and the "404 is no lyrics" HTTP rule, on OkHttp instead of Ktor. |
| `NeonExternalLyrics.kt` | `LyricsClient.kt`, `LyricsRepository.kt` | The automatic provider loop: ask each source in order, prefer the most precisely timed result, stop at the first word-synced one. |
| `LyricsTranslationClient.kt` | `LyricsTranslationClient.kt` | Google Translate (with its romanization), Google romanization, DeepL keyless, line batching and marker splitting. Metrolist's AI-provider translation is not ported. |
| `NeonLyricsTranslator.kt` | `LyricsTranslationClient.kt`, `LyricsRepository.kt` | The translation flow: skip lines already in the target language, cache per song, show under each line. |
