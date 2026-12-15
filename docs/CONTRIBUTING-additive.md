# Contributing to NeonPlayer: additive changes only

NeonPlayer is a fork of PixelPlayerOSS, and we merge its new releases in regularly. The
conventions for building and testing are in upstream's [`CONTRIBUTING.md`](../CONTRIBUTING.md);
this page covers only what keeps those merges cheap. Read it with
[`UPSTREAM_SYNC.md`](UPSTREAM_SYNC.md) (how a merge runs) and [`OUR_CODE.md`](OUR_CODE.md)
(which paths are ours).

## The rule

1. **Our code goes in our own new files and folders.** Upstream cannot conflict with a file it
   does not have.
2. **Edits to upstream files are small hook lines,** each marked with a `// NEON:` comment.
3. **No renames, no moves, no package changes, no reformatting** of upstream files. A reformat
   touches every line, and every line then conflicts on the next merge.
4. **Never rebase or cherry-pick.** Merge upstream into `main` (see `UPSTREAM_SYNC.md`).

If a change cannot be done additively, say so in the PR and explain why before writing it.

## Where new code goes

| You are adding | Put it in |
| --- | --- |
| YouTube code (client, resolver, proxy, downloads) | `pp/data/youtube/` |
| YouTube screens and ViewModels | `pp/presentation/youtube/` |
| Spotify and other playlist import | `pp/data/spotify/` and `pp/data/playlist/` (new) |
| A new screen for NeonPlayer | `pp/presentation/<feature>/` (new folder), wired in with one route line in `AppNavigation.kt` |
| A new Room entity or DAO | A new file in `pp/data/database/`, registered with one line in `PixelPlayerDatabase.kt` |
| A new string | `app/src/main/res/values/strings_<feature>.xml` (new file), so upstream string files stay untouched |
| A new unit test | `app/src/test/java/com/lostf1sh/pixelplayeross/` in the matching new or existing folder |

A new file in an upstream folder is fine when the feature belongs there (for example
`pp/presentation/screens/LibraryHistoryTab.kt`). What matters is that the file is new.

Hilt bindings for our classes can go in a new module file under `pp/di/`. `AppModule.kt` only
gets a hook when an existing binding has to change.

## The hook marker: `// NEON:`

When an upstream file must change, mark the change with `// NEON:` followed by one short reason:

```kotlin
// NEON: play youtube:// URIs through the YouTube proxy
val source = if (uri.scheme == "youtube") youTubeSource(uri) else cloudSource(uri)
```

- Put the marker on the line above the hook, or at the end of a one-line hook.
- Keep the hook to the smallest change possible. Logic goes in our own file; the hook only calls it.
- In XML use `<!-- NEON: ... -->`. In `.gradle.kts` and `.toml` use `// NEON:` (or `# NEON:` in `.properties`).
- Find every hook with `git grep -n "NEON:"`. During a merge, a conflict on a marked line is a
  hook to re-apply; a conflict on an unmarked upstream line should not happen, so check `OUR_CODE.md`.

## Before you open a PR

- Check the change is additive: `git diff --numstat origin/main...HEAD -- <upstream paths>`
  should show only small `NEON:` hunks. Any large upstream diff needs a reason in the PR.
- If you add or change an upstream file, add its row to `OUR_CODE.md` (path, line count, why).
- If you add a new top-level folder of ours, add it to section 1 of `OUR_CODE.md`.
- Room: a schema change bumps the version and adds a migration. Never lower the version
  (`UPSTREAM_SYNC.md` explains why).
- Run the build and unit tests from `CONTRIBUTING.md` and include the results in the PR. On the
  shared build machine, run them one at a time.
