package dev.nightshell.terminal.discord

import dev.nightshell.settings.Settings

/** Small seam so the default-off toggle can be tested without Android. */
interface PresenceToggleStore {
    fun isEnabled(): Boolean
    fun setEnabled(enabled: Boolean)
}

class DiscordPresenceSettings(private val store: PresenceToggleStore) {
    val enabled: Boolean get() = store.isEnabled()

    fun setEnabled(enabled: Boolean) {
        store.setEnabled(enabled)
    }

    companion object {
        const val KEY = "discord_rich_presence"
        const val DEFAULT = false
    }
}

object SettingsPresenceToggleStore : PresenceToggleStore {
    override fun isEnabled(): Boolean = Settings.discord_rich_presence

    override fun setEnabled(enabled: Boolean) {
        Settings.discord_rich_presence = enabled
    }
}
