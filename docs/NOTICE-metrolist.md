# Code ported from Metrolist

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
