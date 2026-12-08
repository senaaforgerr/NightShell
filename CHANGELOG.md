# Changelog

## NightShell 0.1.2 Beta — Discord Rich Presence

### Added

- Optional Discord Rich Presence, off by default and controlled under Settings → Discord.
- Smart activity detection for build/run commands, the editor, the file browser, and terminal
  sessions. Raw commands, paths, file contents, and terminal output are never published.
- Presence updates reuse the session start timestamp.
- High-contrast 1024x1024 presence artwork served from a pinned public URL.
- Debug-only startup traces for cold-start measurements.

### Fixed

- Cold start and dark screen caused by an unshrunk debug artifact: 19 dex files and 67.6 MB were
  reduced to 1 dex and about 8 MB with R8, keeping JNI and Discord classes.
- Rootfs installation is checked before the first composition, so the setup screen no longer
  flashes on cold start.
- Legacy update cleanup and Discord SDK preparation run off the main thread.
- Discord presence timestamps and packaging.
- Small images that were not present in the Discord portal could make Discord reject the activity;
  they are omitted until all keys exist.
- Discord voice/OAuth permissions and components are stripped from the APK.

### Compatibility

- `versionName`: `0.1.2-beta`
- `versionCode`: `3`
- `applicationId` and namespace are unchanged: `dev.nightshell.app`.
- Signing: `0.1.2 Beta` moves from the public test key to a production key. Users on `0.1.0` or
  `0.1.1` must uninstall once before installing; this deletes NightShell app data, including the
  Ubuntu rootfs. Back up files first.
- Once `0.1.2-beta` is installed, later beta builds signed with the same key update in place and
  keep the rootfs, sessions, settings, and installed packages.
- This is a pre-release. Stable `0.1.2` will follow after beta feedback.

## NightShell 0.1.1 — Stable Maintenance Release

### Fixed

- Fixed Nerd Font rendering and glyph compatibility for terminal Powerline and icon glyphs.
- Fixed File Manager crashes on very large directories.
- Fixed Editor crashes when opening large files.
- Fixed horizontal scrolling for long lines in the Editor.

### Improved

- Improved File Manager loading and memory performance.
- Improved file browsing performance with bounded directory listings and cancellable loads.
- Improved Editor rendering and memory handling for large documents.
- Improved terminal font configuration with the bundled JetBrainsMono Nerd Font Mono.
- Improved application stability by limiting the debug-only ANR watchdog to debug builds.
- Preserved existing user data, sessions, settings, permissions, and installed packages.

### Compatibility

- `versionName`: `0.1.1`
- `versionCode`: `2`
- `applicationId` and namespace are unchanged.
- Existing custom terminal fonts are preserved; resetting the font restores the bundled Nerd Font.
- Files above the editable limit open in a read-only preview with a Hex Viewer action.
- Directory listings above 20,000 entries are truncated with a visible notice.
