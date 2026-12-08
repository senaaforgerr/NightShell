# Release process

The release workflow is `.github/workflows/release.yml`. It builds from a tag, verifies the
artifact, and only then publishes a GitHub pre-release.

## Required repository secrets

| Secret | Contents |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 of the production PKCS#12/JKS keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Release key alias |
| `ANDROID_KEY_PASSWORD` | Release key password |
| `DISCORD_SDK_TOKEN` | Token with read access to the private `nightshell-sdk-build` release asset |

Create `DISCORD_SDK_TOKEN` as a fine-grained token scoped to `senaaforgerr/nightshell-sdk-build`
with **Contents: read** only. Do not reuse a personal token with broader scopes.

## Optional repository variables

| Variable | Purpose |
| --- | --- |
| `RELEASE_CERT_SHA256` | Pins the expected APK signing certificate fingerprint |
| `DISCORD_APPLICATION_ID` | Overrides the compiled Discord Application ID |

## Dry run before tagging

A manual dispatch builds and verifies the release variant without publishing:

```bash
gh workflow run release.yml --repo senaaforgerr/NightShell --ref main -f publish=false
gh run list --workflow=release.yml --limit 1
gh run watch <run-id> --exit-status
```

The dry run uploads `NightShell-<version>.apk` and its `.sha256` as workflow artifacts. It does not
create a release.

## Beta tag

Create the tag only after the dry run has passed and the version in `app/build.gradle.kts` matches
the intended tag:

```bash
git switch main
git pull --ff-only origin main
git tag -a v0.1.2-beta -m "NightShell 0.1.2 Beta"
git push origin v0.1.2-beta
```

The workflow rejects a tag that does not point at the current `origin/main` tip. For later betas,
use `v0.1.2-beta.1`, `v0.1.2-beta.2`, and bump `versionCode` every time.

## Signing migration

`v0.1.0` and `v0.1.1` were signed with the public Android test key. Android refuses an in-place
update when the certificate changes. If the production key is different, users must uninstall the
old build once; that removes app data, including the Ubuntu rootfs. Decide this before publishing a
beta, and state it in the release notes.
