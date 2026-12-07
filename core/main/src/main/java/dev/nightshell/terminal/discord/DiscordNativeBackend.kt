package dev.nightshell.terminal.discord

import dev.nightshell.terminal.BuildConfig

class DiscordNativeBackend : PresenceBackend {
    override fun isAvailable(): Boolean =
        BuildConfig.DISCORD_RICH_PRESENCE_AVAILABLE && DiscordPresenceNative.load()

    override fun start(snapshot: PresenceSnapshot): Boolean {
        if (!DiscordPresenceNative.load()) return false
        return DiscordPresenceNative.start(BuildConfig.DISCORD_APPLICATION_ID, snapshot)
    }

    override fun update(snapshot: PresenceSnapshot) {
        if (!DiscordPresenceNative.load()) return
        DiscordPresenceNative.update(snapshot)
    }

    override fun clear() {
        if (DiscordPresenceNative.load()) DiscordPresenceNative.clear()
    }

    override fun stop() {
        if (DiscordPresenceNative.load()) DiscordPresenceNative.stop()
    }
}
