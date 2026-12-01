# NightShell

[![Android CI](https://github.com/reylakey556-ui/NightShell/actions/workflows/android.yml/badge.svg)](https://github.com/reylakey556-ui/NightShell/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3ddc84.svg)](#requirements)

NightShell is a Material 3 terminal emulator for Android with a real Ubuntu 26.04 LTS
userland. It runs the distribution through PRoot, so no root is required, and keeps
sessions alive in a foreground service.

It is a fork of [ReTerminal](https://github.com/RohitKushvaha01/ReTerminal) and keeps the
MIT license.

## Features

- **Multiple sessions** — add, rename, reorder, close and restart tabs. A session that
  exits can be restarted from the bar above the terminal.
- **Ubuntu 26.04 LTS** — arm64, armhf and amd64 rootfs, downloaded on first launch and
  checked against the published `SHA256SUMS`. Rooted devices can switch to chroot.
- **Termux terminal engine** — the terminal emulator and view used by Termux, with true
  color and 256-color palettes.
- **Material 3 theming** — dynamic color on Android 12+, AMOLED black, custom background
  and font, adjustable text size.
- **Virtual keys and shortcuts** — configurable extra keys and keyboard shortcuts for
  paste, new session and more.
- **Foreground service** — sessions keep running while the app is in the background, with
  a notification.

## How it works

```mermaid
flowchart LR
    user([User]) --> ui["Compose UI"]
    ui -->|no rootfs yet| installer["UbuntuInstaller"]
    installer -->|GET tarball| mirror[("Ubuntu image server")]
    installer -->|extract, verify, repair| rootfs[("Ubuntu rootfs")]
    ui -->|bind, create session| service["SessionService"]
    service -->|spawn shell| proot["proot"]
    proot -->|enter rootfs, exec bash| rootfs
```

On first launch the app downloads `ubuntu-base-26.04.1-base-<arch>.tar.gz` from
`cdimage.ubuntu.com`, checks it against the published `SHA256SUMS` when the server offers
one, extracts it with the system `tar` and writes a marker file. If the device refuses the
hard links Ubuntu uses for its coreutils applets, the installer rebuilds them from
`/usr/bin/coreutils`. Later launches skip setup and go straight to the terminal.

Every session is a `TerminalSession` created by `SessionService` and rendered by a single
`TerminalView`; only the active session repaints the screen.

## Requirements

- Android 8.0 (API 26) or newer
- `arm64-v8a`, `armeabi-v7a` or `x86_64`
- About 350 MB of free storage for the rootfs
- A network connection on first launch

## Install

Debug builds are published as CI artifacts:

1. Open [Actions](https://github.com/reylakey556-ui/NightShell/actions/workflows/android.yml)
   and pick the latest green run.
2. Download the `NightShell-Debug` artifact.
3. Install `app-debug.apk`.

Debug builds use the test key committed in the repository, so a new build installs over an
older one.

## Build

You need JDK 21 and an Android SDK with platform 37, build-tools 37.0.0, NDK 29.0.13846066
and CMake 3.22.1.

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Build from a git
checkout: the module configuration reads the commit with `git rev-parse`.

## Project layout

| Path | Contents |
| --- | --- |
| `app/` | Application manifest and signing configuration |
| `core/main/` | Compose UI, session service, setup flow and terminal screens |
| `core/proot/` | PRoot and its loader, built with the NDK |
| `core/components/` | Compose preference widgets |
| `core/resources/` | Strings and shared resources |

## Troubleshooting

**Setup fails or the image looks corrupted.** The setup screen keeps the last 400 log
lines. Use **Copy log** there, or run `adb logcat -s NightShellSetup`. The log names the
failing phase and the tar output.

**`apt` reports `readlink: not found` or `uname: not found`.** Ubuntu 26.04 ships coreutils
as one multicall binary with hard-linked applets, and some devices refuse those links
during extraction. NightShell rebuilds the applets after extraction and repairs an
existing rootfs when the app starts. Relaunch the app, then run `apt --fix-broken install`.

## Contributing

Bug reports and pull requests are welcome. Keep changes focused, match the existing
structure, and make sure the Android CI workflow is green before opening a pull request.

## License

NightShell is released under the [MIT License](LICENSE).

Copyright © 2026 Senaa. Based on
[ReTerminal](https://github.com/RohitKushvaha01/ReTerminal), copyright © 2024 Rohit
Kushvaha, also MIT. Terminal rendering uses the `terminal-view` and `terminal-emulator`
modules from [Termux](https://github.com/termux/termux-app); see that repository for their
licensing.
