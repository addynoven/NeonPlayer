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
