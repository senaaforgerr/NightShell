package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresenceTextTest {
    @Test
    fun `file names lose every path segment`() {
        assertEquals("main.cpp", PresenceText.fileName("/root/private/project/src/main.cpp"))
        assertEquals("main.cpp", PresenceText.fileName("""C:\Users\someone\main.cpp"""))
    }

    @Test
    fun `control characters and blank values are rejected`() {
        assertNull(PresenceText.fileName(null))
        assertNull(PresenceText.fileName("   "))
        assertNull(PresenceText.fileName("."))
        assertNull(PresenceText.fileName(".."))
        assertEquals("main.cpp", PresenceText.fileName("main\u0000.cpp"))
    }

    @Test
    fun `long values are bounded`() {
        assertEquals(PresenceText.MAX_FILE_NAME, PresenceText.fileName("x".repeat(200))!!.length)
        assertEquals(PresenceText.MAX_PROJECT_NAME, PresenceText.projectName("p".repeat(200))!!.length)
        assertEquals(PresenceText.MAX_LANGUAGE_NAME, PresenceText.language("l".repeat(200))!!.length)
    }

    @Test
    fun `environment is a fixed privacy-safe string`() {
        assertEquals(
            "Coding in Ubuntu 24.04",
            PresenceText.environment(android = false, ubuntuVersion = "24.04")
        )
        assertEquals(
            "Coding in Android",
            PresenceText.environment(android = true, ubuntuVersion = "24.04")
        )
    }
}
