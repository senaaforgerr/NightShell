package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceEngineTest {
    private fun engine() = PresenceEngine("Coding in Ubuntu 24.04")

    @Test
    fun `no presence without a session`() {
        val engine = engine()
        assertNull(engine.snapshot())
        assertNull(engine.nextSnapshot())
    }

    @Test
    fun `terminal session is the base state`() {
        val engine = engine()
        engine.startSession(1_700_000_000, "Coding in Ubuntu 24.04")

        val snapshot = engine.snapshot()!!

        assertEquals(PresenceKind.TERMINAL, snapshot.kind)
        assertEquals("Coding in Ubuntu 24.04", snapshot.details)
        assertEquals("Terminal session", snapshot.state)
        assertEquals(PresenceAssets.LARGE, snapshot.largeImageKey)
        assertEquals("NightShell", snapshot.largeText)
        assertEquals(1_700_000_000L, snapshot.startTimestampSeconds)
    }

    @Test
    fun `editor state reports only the file name and no path`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")
        engine.setRoute(PresenceRoute.EDITOR)
        engine.setEditor("/root/private/main.cpp", "C++", "NightShell")

        val snapshot = engine.snapshot()!!

        assertEquals(PresenceKind.CODING, snapshot.kind)
        assertEquals("Editing main.cpp", snapshot.state)
        assertEquals("", snapshot.smallText)
        assertEquals("NightShell", snapshot.largeText)
        assertFalse(snapshot.key.contains("/root/private"))
    }

    @Test
    fun `build and run commands override the current route`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")
        engine.setRoute(PresenceRoute.EDITOR)
        engine.setEditor("main.cpp", "C++", "NightShell")

        engine.setCommand(CommandKind.BUILD)
        assertEquals(PresenceKind.BUILDING, engine.snapshot()!!.kind)
        assertEquals("Building project", engine.snapshot()!!.state)

        engine.setCommand(CommandKind.RUN)
        assertEquals(PresenceKind.RUNNING, engine.snapshot()!!.kind)
        assertEquals("Running application", engine.snapshot()!!.state)

        engine.setCommand(CommandKind.NONE)
        assertEquals(PresenceKind.CODING, engine.snapshot()!!.kind)
    }

    @Test
    fun `session timestamp survives activity changes`() {
        val engine = engine()
        engine.startSession(42_000, "Coding in Android")
        engine.setRoute(PresenceRoute.FILES)
        engine.setCommand(CommandKind.BUILD)

        assertEquals(42_000L, engine.snapshot()!!.startTimestampSeconds)
        engine.setCommand(CommandKind.NONE)
        engine.setRoute(PresenceRoute.EDITOR)
        engine.setEditor("Main.kt", "Kotlin", null)
        assertEquals(42_000L, engine.snapshot()!!.startTimestampSeconds)
    }

    @Test
    fun `ending a session clears the presence`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")
        engine.setCommand(CommandKind.RUN)

        engine.endSession()

        assertNull(engine.snapshot())
        assertNull(engine.nextSnapshot())
        assertFalse(engine.isSessionActive)
    }

    @Test
    fun `duplicate snapshots are suppressed`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")

        assertTrue(engine.nextSnapshot() != null)
        assertNull(engine.nextSnapshot())

        engine.setRoute(PresenceRoute.EDITOR)
        assertTrue(engine.nextSnapshot() != null)
        assertNull(engine.nextSnapshot())
    }

    @Test
    fun `exploring files is lower priority than coding`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")
        engine.setRoute(PresenceRoute.FILES)
        assertEquals(PresenceKind.EXPLORING, engine.snapshot()!!.kind)

        engine.setRoute(PresenceRoute.EDITOR)
        assertEquals(PresenceKind.CODING, engine.snapshot()!!.kind)

        engine.setRoute(PresenceRoute.TERMINAL)
        assertEquals(PresenceKind.TERMINAL, engine.snapshot()!!.kind)
    }

    @Test
    fun `large image survives route changes while optional small images are omitted`() {
        val engine = engine()
        engine.startSession(7_000, "Coding in Ubuntu 24.04")

        engine.setRoute(PresenceRoute.TERMINAL)
        assertEquals(PresenceAssets.LARGE, engine.snapshot()!!.largeImageKey)
        assertEquals("", engine.snapshot()!!.smallImageKey)

        engine.setRoute(PresenceRoute.EDITOR)
        assertEquals(PresenceAssets.LARGE, engine.snapshot()!!.largeImageKey)
        assertEquals("", engine.snapshot()!!.smallImageKey)

        engine.setRoute(PresenceRoute.FILES)
        val exploring = engine.snapshot()!!
        assertEquals(PresenceAssets.LARGE, exploring.largeImageKey)
        assertEquals("", exploring.smallImageKey)
        assertEquals("", exploring.smallText)
        assertEquals(7_000L, exploring.startTimestampSeconds)
    }

    @Test
    fun `long file names are bounded`() {
        val engine = engine()
        engine.startSession(1_000, "Coding in Ubuntu 24.04")
        engine.setRoute(PresenceRoute.EDITOR)
        engine.setEditor("x".repeat(200), "Kotlin", "NightShell")

        val state = engine.snapshot()!!.state
        assertTrue(state.length <= "Editing ".length + PresenceText.MAX_FILE_NAME)
    }
}
