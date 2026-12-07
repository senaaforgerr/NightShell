package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordPresenceSettingsTest {
    private class MemoryStore(var value: Boolean = false) : PresenceToggleStore {
        override fun isEnabled(): Boolean = value
        override fun setEnabled(enabled: Boolean) {
            value = enabled
        }
    }

    @Test
    fun `the toggle defaults to off`() {
        val settings = DiscordPresenceSettings(MemoryStore())

        assertFalse(settings.enabled)
        assertEquals("discord_rich_presence", DiscordPresenceSettings.KEY)
        assertFalse(DiscordPresenceSettings.DEFAULT)
    }

    @Test
    fun `the toggle round trips through the store`() {
        val store = MemoryStore()
        val settings = DiscordPresenceSettings(store)

        settings.setEnabled(true)
        assertTrue(settings.enabled)
        assertTrue(store.value)

        settings.setEnabled(false)
        assertFalse(settings.enabled)
        assertFalse(store.value)
    }
}
