# Changelog

<!-- Draft prepared locally for the stable release. Not published yet. -->

## Nightly Shell 0.1.1 — Stable Maintenance Release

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
