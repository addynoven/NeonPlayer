# NeonPlayer Release Automation

`.github/workflows/release.yml` builds the signed release APKs on GitHub Actions, so a release
does not depend on the build PC. It produces two APKs:

- `NeonPlayer-<version>-universal.apk` (all ABIs, one file)
- `NeonPlayer-<version>-arm64-v8a.apk` (64-bit ARM only, smaller)

## Repository secrets

Set these under **Settings → Secrets and variables → Actions**. The names must match exactly.

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | The release keystore (`.jks`) encoded as one line of base64. |
| `KEYSTORE_PASSWORD` | Password of the keystore. |
| `KEY_ALIAS` | Alias of the signing key inside the keystore. |
| `KEY_PASSWORD` | Password of the signing key. |

Encode the keystore on your own machine (never commit it, never paste it into an issue):

```sh
gh secret set KEYSTORE_BASE64 < <(base64 -w0 /path/to/release.jks)
gh secret set KEYSTORE_PASSWORD
gh secret set KEY_ALIAS
gh secret set KEY_PASSWORD
```

`gh secret set NAME` without a value prompts for it, so the password does not appear in the
shell history.

Keep an offline backup of the keystore and its passwords. Losing the signing key means
installed copies can never receive an update signed by a new key.

The workflow fails before building if any of the four secrets is empty. It never prints them;
GitHub masks secret values in logs.

## How signing works in CI

`app/build.gradle.kts` reads an untracked `keystore.properties` at the repository root. The
release job writes that file from the secrets at build time and deletes it, and the decoded
keystore, when it finishes. The keystore is written under `$RUNNER_TEMP`, not into the checkout.
Nothing secret is committed.

## Release steps

1. Pick the version. Update `APP_VERSION_NAME` and increment `APP_VERSION_CODE` in
   `gradle.properties`. Move the `CHANGELOG.md` entries from `Unreleased` to the new version.
2. Commit on `main` and push it.
3. Tag the commit as `v<APP_VERSION_NAME>` and push the tag:

   ```sh
   git tag v0.8.0
   git push origin v0.8.0
   ```

4. The **Release** workflow runs on the tag. It checks that the tag equals
   `v<APP_VERSION_NAME>` and fails if not. It then builds both APKs, verifies their signatures
   with `apksigner`, and creates a GitHub release for the tag with both APKs attached and
   generated notes.
5. Open the release, check that both APKs are attached, and edit the notes if needed.

Any tag matching `v*` triggers the workflow. A pre-release tag such as `v0.8.0-alpha.1` only
passes the version check when `APP_VERSION_NAME` is also `0.8.0-alpha.1`.

## Manual run (no release)

Run **Actions → Release → Run workflow** on a branch to build the signed APKs without
publishing anything. The APKs appear as the `neonplayer-release-apks` workflow artifact.
The manual run skips the tag-version check and creates no GitHub release.

## Re-running a release

If a tag's release already exists, the release step fails on purpose so nothing is
overwritten. To redo it, delete the GitHub release (keep or delete the tag as needed), then
re-run the failed workflow or push the tag again.

## Local signed builds

The local procedure in [RELEASE.md](RELEASE.md) still works, using the untracked
`keystore.properties` on your machine. CI does not read that file.
