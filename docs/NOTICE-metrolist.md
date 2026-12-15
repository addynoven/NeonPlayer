# Code ported from Metrolist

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
