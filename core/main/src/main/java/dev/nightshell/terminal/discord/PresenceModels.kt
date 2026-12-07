package dev.nightshell.terminal.discord

/** The part of NightShell that currently has focus. */
enum class PresenceRoute {
    TERMINAL,
    EDITOR,
    FILES,
}

/** A locally classified terminal command. The raw command is never stored or published. */
enum class CommandKind {
    NONE,
    BUILD,
    RUN,
}

enum class PresenceKind {
    BUILDING,
    RUNNING,
    CODING,
    TERMINAL,
    EXPLORING,
    IDLE,
}

/**
 * Discord asset keys that must exist in the Discord application, see docs/discord-rich-presence.md.
 *
 * The portal assigns the key when the image is uploaded and lowercases it. [LARGE] is the key of
 * the artwork currently uploaded for NightShell; replace it if the application uses a different
 * upload. Small images are optional and simply do not render when their key is absent.
 */
object PresenceAssets {
    const val LARGE = "1796665298301"
    const val TOOL_TERMINAL = "tool_terminal"
    const val TOOL_EDITOR = "tool_editor"
    const val TOOL_FILES = "tool_files"
}

data class PresenceSnapshot(
    val kind: PresenceKind,
    val details: String,
    val state: String,
    val largeImageKey: String,
    val largeText: String,
    val smallImageKey: String,
    val smallText: String,
    val startTimestampSeconds: Long?,
) {
    /** Stable identity used for duplicate suppression. */
    val key: String
        get() = buildString {
            append(kind.name).append('\u0000')
            append(details).append('\u0000')
            append(state).append('\u0000')
            append(largeImageKey).append('\u0000')
            append(largeText).append('\u0000')
            append(smallImageKey).append('\u0000')
            append(smallText).append('\u0000')
            append(startTimestampSeconds ?: "")
        }
}
