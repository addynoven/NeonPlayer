# Code ported from Metrolist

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
