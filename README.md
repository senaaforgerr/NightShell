# NightShell

**NightShell** is a Material 3 terminal emulator for Android, built on
[Termux's](https://github.com/termux/termux-app) TerminalView.

It is a fork of [ReTerminal](https://github.com/RohitKushvaha01/ReTerminal) and
keeps the same MIT license.

## Features

- Basic terminal with multiple live sessions
- Virtual keys and configurable keyboard shortcuts
- Ubuntu 26.04 LTS environment via bundled PRoot (downloaded on first launch)
- Dynamic color and AMOLED themes

## Build

NightShell is built with Gradle. The CI workflow builds a debug APK on every
push to `main`.

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## License

MIT. See [LICENSE](LICENSE).
