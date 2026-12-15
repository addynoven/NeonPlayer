# Code ported from Metrolist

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
