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
 * Discord image identifiers, see docs/discord-rich-presence.md.
 *
 * [LARGE] is a public HTTPS URL instead of a Developer Portal asset key. The Social SDK accepts
 * external URLs for `ActivityAssets.largeImage`, and this bypasses the unverified portal asset path
 * that left the Android client showing an empty tile. The image is 1024x1024, public, and pinned to
 * the commit that added it, so a later branch rewrite cannot change what the URL serves. Keep it
 * under the SDK's 300-character image limit.
 *
 * Small images stay optional portal keys; a missing key is simply not rendered by Discord.
 */
object PresenceAssets {
    const val LARGE =
        "https://raw.githubusercontent.com/senaaforgerr/NightShell/" +
            "81d31ea857d573a45f9c6c39d1da02e1f13e6236/assets/discord/presence.png"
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
