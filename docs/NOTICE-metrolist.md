# Code ported from Metrolist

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
