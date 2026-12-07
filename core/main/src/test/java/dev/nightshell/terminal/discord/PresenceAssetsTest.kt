package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceAssetsTest {
    @Test
    fun `large image is a bounded https png url`() {
        val url = PresenceAssets.LARGE

        assertTrue(url.startsWith("https://"))
        assertTrue(url.endsWith(".png"))
        // The SDK rejects image values outside 1..300 characters.
        assertTrue(url.length in 1..300)
        assertFalse(url.contains(' '))
    }

    @Test
    fun `small image keys are non-empty and distinct`() {
        val keys = listOf(
            PresenceAssets.TOOL_TERMINAL,
            PresenceAssets.TOOL_EDITOR,
            PresenceAssets.TOOL_FILES,
        )

        assertTrue(keys.all { it.isNotBlank() })
        assertEquals(keys.size, keys.toSet().size)
    }
}
