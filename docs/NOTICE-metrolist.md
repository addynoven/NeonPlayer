# Code ported from Metrolist

Parts of NeonPlayer are ported from [Metrolist](https://github.com/MetrolistGroup/Metrolist)
(GPL-3.0, the same licence as NeonPlayer). Each ported file keeps Metrolist's original
header and carries the line "Ported from Metrolist (GPL-3.0)". Logic is copied and adapted
to compile here; the UI is NeonPlayer's own.

| NeonPlayer file | Ported from (Metrolist, commit `7e91a90`) | What |
| --- | --- | --- |
| `app/src/main/java/com/lostf1sh/pixelplayeross/data/shelves/LocalHomeShelves.kt` | `shared/.../db/daos/SongDao.kt` (`quickPicks`, `forgottenFavorites`, `mostPlayedSongs`), `shared/.../viewmodels/HomeViewModel.kt` (`classicQuickPicks`, Keep listening = most played, last 30 days, 20 songs), `shared/.../ui/screens/HomeShelfBuilder.kt` (shelf order, de-duplication, minimum of 5 for Keep listening) | Local Home shelves: Keep listening, Quick picks, Forgotten favorites |
