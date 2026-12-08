# NightShell

<p align="center">
  <img src="assets/terminal.jpg" width="300" alt="NightShell terminal running a session on Ubuntu 24.04 LTS">
  <br>
  <sub>NightShell on Ubuntu 24.04 LTS</sub>
</p>

<p align="center">
  <strong>A Material 3 terminal for Android with a real Ubuntu 24.04 userland. No root required.</strong>
</p>

<p align="center">
  <a href="https://github.com/senaaforgerr/NightShell/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/senaaforgerr/NightShell/android.yml?branch=main&style=flat-square&label=CI" alt="Android CI"></a>
  <a href="https://github.com/senaaforgerr/NightShell/releases"><img src="https://img.shields.io/github/v/release/senaaforgerr/NightShell?style=flat-square&sort=semver" alt="Latest release"></a>
  <a href="https://github.com/senaaforgerr/NightShell/releases/latest"><img src="https://img.shields.io/github/v/release/senaaforgerr/NightShell?style=flat-square&label=stable&sort=semver" alt="Stable version"></a>
  <a href="https://github.com/senaaforgerr/NightShell/releases"><img src="https://img.shields.io/github/downloads/senaaforgerr/NightShell/total?style=flat-square&label=downloads" alt="Total downloads"></a>
  <img src="https://img.shields.io/badge/Ubuntu-24.04-E95420?style=flat-square" alt="Ubuntu 24.04">
  <a href="#requirements"><img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square" alt="Android 8.0+"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/senaaforgerr/NightShell?style=flat-square" alt="MIT License"></a>
</p>

NightShell runs an Ubuntu 24.04 LTS userland on Android through PRoot, then puts a
terminal in front of it. Multiple sessions stay alive in a foreground service, Nerd Font
glyphs render out of the box, and the terminal engine is the one Termux uses.

Around the terminal are the tools you need to work on the same files: a file manager, a
text editor with syntax highlighting, an image viewer with EXIF data, and a hex viewer
with byte editing. They read the same rootfs and shared storage that the shell sees, so a
file saved in the editor is already there when you switch back to the prompt.

NightShell is a fork of [ReTerminal](https://github.com/RohitKushvaha01/ReTerminal) and
stays under the MIT license.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="assets/filemanager.jpg" width="280" alt="File manager showing Python files with Material icons"><br><sub>File manager: icons, breadcrumbs, actions</sub></td>
    <td align="center"><img src="assets/editor.jpg" width="280" alt="Text editor showing a highlighted Lua file with tabs"><br><sub>Editor: tabs, highlighting, line and column</sub></td>
  </tr>
</table>

## Features

**Terminal**

- Multiple sessions with add, rename, reorder, close and restart. A session that exits can
  be restarted from the bar above the terminal.
- A foreground service keeps sessions running while the app is in the background.
- JetBrainsMono Nerd Font Mono is bundled, so Powerline and icon glyphs work without
  installing a font.
- Terminal rendering comes from the Termux `terminal-view` and `terminal-emulator` modules.
- Configurable extra keys and keyboard shortcuts for paste, new session and more.

**Files and editing**

- File manager for the Ubuntu home, the rootfs, shared storage and app files, with copy,
  cut, paste, rename, trash, restore, undo, search, sort, hidden files, sharing and
  opening files in another app.
- Text editor with tabs, syntax highlighting, find and replace, crash-safe drafts and
  atomic saves. Files larger than 2 MiB are refused with a pointer to the hex viewer.
- Image viewer with pinch zoom, pan, EXIF details and previous/next navigation.
- Hex viewer with text or hex search, byte editing with undo and redo, byte insertion, and
  ELF/DEX/APK summaries.
- Material file icons for source files, archives, media and more.

**Look and feel**

- Material 3 interface with dynamic color on Android 12+, an AMOLED black theme, custom
  background and adjustable terminal text size.
- Ubuntu 24.04 LTS on arm64, armhf and amd64 devices. Rooted devices can switch from PRoot
  to chroot.

## Install

Download the latest APK from [Releases](https://github.com/senaaforgerr/NightShell/releases).

| Build | Package | App label | Notes |
| --- | --- | --- | --- |
| Release | `dev.nightshell.app` | NightShell | Release variant, no `-debug` suffix |
| Debug (CI) | `dev.nightshell.app.debug` | NightShell-Debug | Can be installed next to the release |

Release builds require production signing material and fail without it. The test key in this
repository is used only by debug and benchmark builds; it is never a release fallback. See
[Build](#build) for the signing inputs.

`0.1.2 Beta` uses a new production signing key. If you are on `0.1.0` or `0.1.1`, uninstall the old
build before installing it; the uninstall removes app data, including the Ubuntu rootfs. Later
`0.1.2` beta builds update in place.

Each release includes a `.sha256` file. Verify the download before installing:

```bash
sha256sum -c NightShell-<version>.apk.sha256
```

## Requirements

| Need | Detail |
| --- | --- |
| Android | 8.0 (API 26) or newer |
| ABI | `arm64-v8a`, `armeabi-v7a` or `x86_64` |
| Storage | Free space for the Ubuntu rootfs and the packages you install |
| Network | Required on first launch to download the rootfs |
| Root | Not required; chroot is available on rooted devices |

## How it works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/architecture-dark.svg">
  <img src="assets/architecture-light.svg" alt="Architecture: Compose UI, SessionService, proot, Ubuntu rootfs, UbuntuInstaller, file manager and editors" width="100%">
</picture>

On first launch, `UbuntuInstaller` downloads `ubuntu-base-24.04.x-base-<arch>.tar.gz`
from `cdimage.ubuntu.com`, checks it against the published `SHA256SUMS` when the mirror
provides one, extracts it with the system `tar`, and writes a marker file. Later launches
skip setup.

Every session is a `TerminalSession` owned by `SessionService`. The service starts
`init-host`, which enters the rootfs with proot, binds `/sdcard`, `/dev` and `/proc`, and
runs `bash` as the `nightshell` user. The first Ubuntu session also runs `apt update`,
`apt upgrade` and installs `curl`, `git`, `ca-certificates` and `sudo`, so it can take a
few minutes.

The file manager and editor use the same rootfs directory that proot mounts. Nothing is
copied between the app and the shell.

## Build

You need JDK 21 and an Android SDK with platform 37, build-tools 37.0.0, NDK
29.0.13846066 and CMake 3.22.1. Build from a git checkout: the module configuration reads
the commit with `git rev-parse`.

```bash
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Release signing reads `/tmp/signing.properties` and `/tmp/xed.keystore` by default; override the
paths with `RELEASE_SIGNING_PROPERTIES` and `RELEASE_KEYSTORE_PATH`. A release build without them
fails. There is no test-key fallback. A CI-only validation build may pass
`-PskipReleaseSigning=true` to inspect the unsigned release variant; that flag must never be used
to publish.

The Discord Social SDK is optional and proprietary. Supply
`-PdiscordSdkAar=/path/discord_partner_sdk.aar` and
`-PdiscordApplicationId=<snowflake>` to include it. Without both, the feature is hidden and no SDK
or JNI code is packaged. The tagged release workflow downloads the AAR from the private build
repository and verifies its SHA-256 before building.

Releases are built by `.github/workflows/release.yml` when a `v*` tag is pushed, or by a manual
`workflow_dispatch` dry run. The workflow runs unit tests and verifies the signing certificate, the
package identity, the version, the Discord native libraries, and the shrunk dex before it can
publish. It attaches the APK and its SHA-256 checksum to the GitHub release. See
[docs/release.md](docs/release.md) for the required secrets and the tagging procedure.

## Project layout

| Path | Contents |
| --- | --- |
| `app/` | Application manifest and signing configuration |
| `core/main/` | Compose UI, terminal, setup flow, file manager, editor and viewers |
| `core/proot/` | PRoot and its loader, built with the NDK |
| `core/components/` | Compose preference widgets |
| `core/resources/` | Strings and shared resources |
| `assets/` | Screenshots and the architecture diagram used by this README |
| `.github/workflows/` | Android CI and tagged release builds |

## Troubleshooting

**Setup fails or the image looks corrupted.** The setup screen keeps the last 400 log
lines. Use **Copy log** there, or run `adb logcat -s NightShellSetup`. The log names the
failing phase and the tar output.

**`apt` reports `readlink: not found` or `uname: not found`.** Ubuntu 24.04 ships GNU
coreutils, which needs the hard links created during rootfs extraction. If a device
refused those links, reinstall the rootfs from the setup screen (or clear the app data) so
the archive is extracted again.

**`Android/data` is not browsable.** Android 11 and newer restrict direct access to other
apps' data directories. This is a platform limit, not a NightShell bug.

## Contributing

Bug reports and pull requests are welcome. Keep changes focused, match the existing
structure, and make sure the Android CI workflow is green before opening a pull request.

## Credits and license

NightShell is released under the [MIT License](LICENSE).

Copyright © 2026 Senaa. Based on
[ReTerminal](https://github.com/RohitKushvaha01/ReTerminal), copyright © 2024 Rohit
Kushvaha, also MIT. Terminal rendering uses the `terminal-view` and `terminal-emulator`
modules from [Termux](https://github.com/termux/termux-app); see that repository for their
licensing.

The bundled JetBrainsMono Nerd Font is licensed under the SIL Open Font License. File icons
come from [Material Icon Theme](https://github.com/PKief/vscode-material-icon-theme).
