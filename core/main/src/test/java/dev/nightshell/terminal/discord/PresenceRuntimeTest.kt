package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceRuntimeTest {
    private class FakeStore(var value: Boolean = false) : PresenceToggleStore {
        override fun isEnabled(): Boolean = value
        override fun setEnabled(enabled: Boolean) {
            value = enabled
        }
    }

    private class FakeBackend(
        var available: Boolean = true,
        var startResult: Boolean = true,
    ) : PresenceBackend {
        var starts = 0
        var updates = 0
        var clears = 0
        var stops = 0
        var availabilityChecks = 0
        var lastStart: PresenceSnapshot? = null

        override fun isAvailable(): Boolean {
            availabilityChecks++
            return available
        }

        override fun start(snapshot: PresenceSnapshot): Boolean {
            starts++
            lastStart = snapshot
            return startResult
        }

        override fun update(snapshot: PresenceSnapshot) {
            updates++
        }

        override fun clear() {
            clears++
        }

        override fun stop() {
            stops++
        }
    }

    private class Fixture(
        enabled: Boolean = false,
        supportedInitially: Boolean = true,
        installedInitially: Boolean = true,
    ) {
        val store = FakeStore(enabled)
        val backend = FakeBackend()
        val engine = PresenceEngine("Coding in Ubuntu 24.04")
        var supported = supportedInitially
        var installed = installedInitially
        val runtime = DiscordPresenceRuntime(
            settings = DiscordPresenceSettings(store),
            backend = backend,
            engine = engine,
            isSupported = { supported },
            isDiscordInstalled = { installed },
        )
    }

    @Test
    fun `disabled by default and no backend work happens`() {
        val f = Fixture()

        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.onRoute(PresenceRoute.EDITOR)
        f.runtime.onCommand(CommandKind.BUILD)

        assertFalse(f.runtime.isEnabled)
        assertFalse(f.runtime.isActive)
        assertEquals(0, f.backend.starts)
        assertEquals(0, f.backend.updates)
        assertEquals(0, f.backend.clears)
        assertEquals(0, f.backend.stops)
        assertEquals(0, f.backend.availabilityChecks)
        assertFalse(f.runtime.publish())
    }

    @Test
    fun `enabling is rejected when the build is unsupported`() {
        val f = Fixture(supportedInitially = false)

        assertFalse(f.runtime.setEnabled(true))
        assertFalse(f.store.value)
        assertEquals(0, f.backend.starts)
    }

    @Test
    fun `enabling is rejected when Discord is not installed`() {
        val f = Fixture(installedInitially = false)

        assertFalse(f.runtime.setEnabled(true))
        assertFalse(f.store.value)
        assertEquals(0, f.backend.starts)
    }

    @Test
    fun `enabling is rejected when the native backend is unavailable`() {
        val f = Fixture()
        f.backend.available = false

        assertFalse(f.runtime.setEnabled(true))
        assertFalse(f.store.value)
        assertEquals(0, f.backend.starts)
    }

    @Test
    fun `enabling before a session is persisted and starts with the session`() {
        val f = Fixture()

        assertTrue(f.runtime.setEnabled(true))
        assertTrue(f.store.value)
        assertEquals(0, f.backend.starts)

        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")

        assertTrue(f.runtime.isActive)
        assertEquals(1, f.backend.starts)
    }

    @Test
    fun `enabling during a session starts immediately`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")

        assertTrue(f.runtime.setEnabled(true))

        assertTrue(f.runtime.isActive)
        assertEquals(1, f.backend.starts)
    }

    @Test
    fun `a failed start leaves the setting off`() {
        val f = Fixture()
        f.backend.startResult = false
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")

        assertFalse(f.runtime.setEnabled(true))
        assertFalse(f.store.value)
        assertFalse(f.runtime.isActive)
    }

    @Test
    fun `disabling clears presence and stops the backend`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.setEnabled(true)

        assertFalse(f.runtime.setEnabled(false))

        assertFalse(f.store.value)
        assertFalse(f.runtime.isActive)
        assertEquals(1, f.backend.clears)
        assertEquals(1, f.backend.stops)
    }

    @Test
    fun `ending the session clears presence`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.setEnabled(true)

        f.runtime.onSessionEnded()

        assertFalse(f.runtime.isActive)
        assertEquals(1, f.backend.clears)
        assertEquals(1, f.backend.stops)
    }

    @Test
    fun `backgrounding does not clear or restart presence`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.setEnabled(true)

        f.runtime.onAppBackgrounded()

        assertTrue(f.runtime.isActive)
        assertEquals(1, f.backend.starts)
        assertEquals(0, f.backend.clears)
        assertEquals(0, f.backend.stops)
    }

    @Test
    fun `publish suppresses duplicate activity`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.setEnabled(true)

        f.runtime.onRoute(PresenceRoute.EDITOR)
        assertTrue(f.runtime.publish())
        assertFalse(f.runtime.publish())
        assertEquals(1, f.backend.updates)

        f.runtime.onRoute(PresenceRoute.FILES)
        assertTrue(f.runtime.publish())
        assertEquals(2, f.backend.updates)
    }

    @Test
    fun `resume does not disable a persisted setting when Discord is missing`() {
        val f = Fixture(enabled = true, installedInitially = false)
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")

        assertFalse(f.runtime.resumeIfEnabled())
        assertTrue(f.store.value)
        assertFalse(f.runtime.isActive)
    }

    @Test
    fun `resume starts a persisted session when Discord becomes available`() {
        val f = Fixture(enabled = true, installedInitially = false)
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        assertFalse(f.runtime.resumeIfEnabled())

        f.installed = true
        assertTrue(f.runtime.resumeIfEnabled())

        assertTrue(f.runtime.isActive)
        assertEquals(1, f.backend.starts)
    }

    @Test
    fun `a delayed start publishes the latest activity`() {
        val f = Fixture(enabled = true, supportedInitially = false)
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        f.runtime.onRoute(PresenceRoute.EDITOR)
        f.runtime.onEditor("main.cpp", "C++", "demo")

        f.supported = true
        assertTrue(f.runtime.resumeIfEnabled())

        assertEquals(1, f.backend.starts)
        assertEquals(PresenceKind.CODING, f.backend.lastStart?.kind)
        assertEquals("Editing main.cpp", f.backend.lastStart?.state)
    }

    @Test
    fun `starting twice does not create a second backend session`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        assertTrue(f.runtime.setEnabled(true))

        f.runtime.onSessionStarted(2_000, "Coding in Ubuntu 24.04")

        assertTrue(f.runtime.isActive)
        assertEquals(1, f.backend.starts)
    }

    @Test
    fun `disabling prevents later presence updates`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        assertTrue(f.runtime.setEnabled(true))
        assertFalse(f.runtime.setEnabled(false))

        val updates = f.backend.updates
        f.runtime.onRoute(PresenceRoute.FILES)

        assertFalse(f.runtime.publish())
        assertEquals(updates, f.backend.updates)
        assertEquals(1, f.backend.clears)
        assertEquals(1, f.backend.stops)
    }

    @Test
    fun `started presence keeps the pinned artwork`() {
        val f = Fixture()
        f.runtime.onSessionStarted(1_000, "Coding in Ubuntu 24.04")
        assertTrue(f.runtime.setEnabled(true))

        assertEquals(PresenceAssets.LARGE, f.backend.lastStart?.largeImageKey)
        assertEquals("", f.backend.lastStart?.smallImageKey)
        assertEquals("", f.backend.lastStart?.smallText)
    }
}
