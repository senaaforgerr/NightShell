# Discord Rich Presence

Optional, off by default. NightShell keeps working with or without the Discord Social SDK and with
or without the Discord Android app.

## What is published

Only these fields leave the device:

| Field | Example | Source |
| --- | --- | --- |
| Application name | `NightShell` | fixed |
| Details | `Coding in Ubuntu 24.04` | fixed environment string |
| State | `Editing main.cpp`, `Building project`, `Running application` | local classification |
| Large image | `presence.png` URL | external HTTPS asset, pinned by commit |
| Large text | project folder name, or `NightShell` | active editor path |
| Small image | *(none while disabled)* | portal assets not yet uploaded |
| Small text | *(none while disabled)* | disabled with the small image |
| Start timestamp | session start (Unix seconds) | `SessionService` lifecycle |

Never published: file contents, absolute paths, raw commands, terminal output, environment
variables, credentials, URLs, device identifiers, or Discord user data.

## Build configuration

The SDK is proprietary and is **not** committed to this repository. Supply the official
`discord_partner_sdk.aar` and the numeric Discord Application ID outside version control:

```bash
./gradlew :app:assembleDebug \
  -PdiscordSdkAar=/absolute/path/discord_partner_sdk.aar \
  -PdiscordApplicationId=1234567890123456789
```

Equivalent environment variables:

```bash
export DISCORD_SDK_AAR=/absolute/path/discord_partner_sdk.aar
export DISCORD_APPLICATION_ID=1234567890123456789
```

- The Application ID is read in exactly one place: `core/main/build.gradle.kts`, then exposed as
  `BuildConfig.DISCORD_APPLICATION_ID`.
- When either value is missing, `DISCORD_RICH_PRESENCE_AVAILABLE` is `false`, the Settings toggle
  is hidden, no CMake target is configured, and no SDK or JNI code is packaged.
- The AAR must come from the official Discord Developer Portal. Targets Social SDK
  `1.11.24259`; the integration uses the official C++ RPC API (`discordpp.h`) behind a thin JNI
  bridge (`core/main/src/main/cpp/discord_presence.cpp`).
- The bridge uses `Client::SetApplicationId`, `Client::UpdateRichPresence`,
  `Client::ClearRichPresence`, and `discordpp::RunCallbacks`. It does **not** call `Client::Connect`,
  does not use bots, Gateway, or OAuth, and only uses the local Discord Android RPC transport.

## Discord Developer Portal

1. Create an application in the [Discord Developer Portal](https://discord.com/developers/applications).
2. Enable the Social SDK / Rich Presence integration for the application as required by Discord.
3. Copy the numeric Application ID into the build property above.
4. Optionally open **Rich Presence → Art Assets** and upload the small images:

| Asset key | Purpose |
| --- | --- |
| `tool_terminal` | optional small image for the terminal |
| `tool_editor` | optional small image while editing |
| `tool_files` | optional small image while browsing files |

They are disabled in `PresenceAssets.SMALL_IMAGES_AVAILABLE` because the current application
portal lists only the large asset. Sending a key that does not exist can make Discord reject the
whole activity, so NightShell sends no small image or small text until all three keys are visible
under the same Application ID. Then set the flag to `true` and rebuild.

The large image is **not** a portal key. `PresenceAssets.LARGE` points at the public 1024x1024
`assets/discord/presence.png` through a commit-pinned `raw.githubusercontent.com` URL. The Social
SDK accepts external URLs for `ActivityAssets.largeImage`, so this path does not depend on the
portal asset being saved under the same application as the Application ID.

This replaced the previous `1796665298301` key. That key did not change what the Android client
rendered after the APK was reinstalled, and the portal upload could not be verified as belonging to
the application used by the SDK. Do not switch back to a portal key unless the portal's Art Assets
page is opened while the URL shows the **same** Application ID that is compiled into the APK, and
the uploaded asset is visibly listed there.

To use portal artwork instead, upload the image, copy the key shown in the portal, replace
`PresenceAssets.LARGE` with that key, and rebuild. Keep the small images disabled unless their keys
are confirmed in the same portal.

The committed image is `assets/discord/presence.png` (1024x1024, RGB PNG, under 512 KB). Keep any
replacement square, public, direct-linkable, and below the SDK's 300-character image limit. Because
the URL is pinned to a commit, changing the file on a branch does not silently change what Discord
fetches; update the URL deliberately.

### Why the previous artwork looked empty

The file named `1796665298301.jpg` is effectively identical to the Discord application icon: a
black background with a blue ribbon. At the size Discord renders the tile, most of it is black, so
even a successful fetch could look like the empty circle. `assets/discord/presence.png` keeps the
ribbon but lifts the background and brightens the ribbon, so the tile is visible in Discord's dark
theme.

## Behaviour

- The toggle is under **Settings → Discord → Discord Rich Presence** and defaults to off.
- Enabling asks the installed Discord app to register NightShell's engine Activity. If Discord is
  missing or the SDK is unavailable, the switch stays off and a short message is shown.
- Presence starts only while a NightShell terminal session is running. Leaving the app does not
  clear it; ending the last session or destroying `SessionService` clears it immediately.
- Activity changes reuse the original session start timestamp (Unix seconds), so the elapsed timer
  does not reset.
- Updates are event-driven, debounced by 1 s, and duplicate snapshots are suppressed before
  touching JNI.
- All `discordpp` client calls happen on one dedicated native worker. `RunCallbacks` is pumped there every 100 ms;
  `nativeStop` clears presence and joins the worker when the feature is disabled or the session ends.
- A build/run command is detected from the visible prompt row after terminal output. The line is
  classified locally and immediately discarded; only `BUILD`, `RUN`, or `NONE` reaches the presence
  engine. Raw commands are never stored.
- Alternate-screen applications (editors, pagers, full-screen TUIs) are ignored by the detector.
- There is no polling loop for activity detection, no wakelock, no extra service, and no background
  job. Terminal observation is driven by the existing `TerminalSessionClient.onTextChanged` callback
  and throttled to 100 ms.
- The idle state is represented by clearing presence when no session remains; NightShell does not
  publish fake activity to keep a profile looking busy.

## Detection priority

1. `Building project` / `Running application` from a classified command
2. `Editing …` while the editor route is active
3. `Terminal session`
4. `Exploring files`
5. No presence (idle / no session)

The classifier understands common build and run forms for Make, CMake, Gradle, Maven, Cargo, Go,
.NET, Flutter/Dart, Swift, Zig, npm/pnpm/yarn/bun, Node/Deno, Vite, Webpack, native compilers,
Docker/Podman Compose, and direct `./binary` execution. It deliberately ignores commands it does not
recognise rather than guessing.

## Startup diagnostics

Cold-start marks are debug-only and use the tag `NightShellStartup`:

- `app_create_start` / `app_create_end`, `rootfs_check`, `font_load`
- `activity_create_start` / `activity_create_end`, `first_frame`, `activity_start`
- `session_attach`, `terminal_attach`, `terminal_visible`

Read them with `adb logcat -s NightShellStartup`. The rootfs is checked once before the first
composition, the 2.47 MB font is parsed on an IO thread, and session setup waits for the first
terminal frame before writing scripts and forking proot. `terminal_visible` is also reported through
`reportFullyDrawn()`.

Rich Presence adds two marks when the feature is enabled:

- `discord_sdk_prepare`: class initialization and native library loading, on the
  `nightshell-discord-sdk` worker.
- `discord_activity_attach`: the cheap `setEngineActivity` call on Main, after preparation.

The SDK is never prepared from `Application.onCreate` or `Activity.onStart`. If the worker is still
loading when the Activity starts, the attach is posted to Main and the UI keeps rendering.

Discord diagnostics use `NightShellDiscord` and print the large/small image values, the SDK
result type/code, the time spent preparing the SDK, the time spent creating the native client,
the time the JNI start/stop calls held their caller, and how long after the worker started the
first presence update was accepted. Only public asset identifiers are logged, never terminal
content or paths.

## Tests

Pure JVM tests live in `core/main/src/test/java/dev/nightshell/terminal/discord/`:

- toggle default and persistence
- no backend work while disabled
- unsupported build / missing Discord / unavailable backend
- start failure
- disable and session-end cleanup
- background survival
- command classification
- priority and timestamps
- duplicate suppression
- path-free file/project/language text
- missing SDK behaviour through the `PresenceBackend` seam
- prepared large-image URL invariants (HTTPS, PNG, SDK length limit)
- rootfs marker/version rules used by the cold-start check
- SDK preparation never runs on the caller thread and the Activity hook never waits for it
- only one preparation runs for concurrent Activity starts; a failed preparation is not retried
- the newest Activity wins when it changes while preparation is in flight
- a delayed start publishes the latest activity and keeps the pinned artwork

Run them with the normal module test task:

```bash
./gradlew :core:main:testDebugUnitTest
```

The no-SDK build is the default and is covered by the existing Android workflow. A build with the
real AAR additionally needs the proprietary artifact and an Application ID; it cannot be reproduced
from public source alone.

## Limitations

- Discord must be installed and signed in on the same Android device. There is no fallback to a bot
  token, OAuth, or the HTTP API.
- Social SDK access/eligibility is controlled by Discord. NightShell cannot grant it in code.
- The terminal detector depends on a prompt ending in one of `$ `, `# `, `❯ `, `➜ `, or `% `. Custom
  prompts without these markers still work for editing/terminal presence but may not classify
  build/run commands.
- Android may stop the app or the service under memory pressure; presence is then cleared with the
  session rather than kept alive artificially.
- The AAR is not redistributed. Release builds must inject it and the Application ID from a private
  location, and must review Discord's license terms before shipping.
- The AAR declares microphone, Bluetooth, and foreground-service permissions plus an
  `AuthenticationActivity` and `ForegroundService` for voice/OAuth.
  `app/src/main/AndroidManifest.xml` removes those permissions and both components with
  `tools:node="remove"` because NightShell only uses the unauthenticated presence path. The no-SDK
  build contains neither the AAR nor its declarations.
- If the native SDK fails after the worker starts (for example Discord restarts), the failure is
  logged and presence stays absent; NightShell keeps running. The next enable or session start
  retries with a fresh worker.
- Discord caches external images by URL. To change the artwork, publish a new commit-pinned URL
  instead of overwriting the file behind an existing URL; clearing Discord's cache is not a reliable
  deployment strategy.
- The external image must remain publicly reachable. If GitHub raw is unavailable on the device's
  network, Discord falls back to its placeholder; the text fields still update.
