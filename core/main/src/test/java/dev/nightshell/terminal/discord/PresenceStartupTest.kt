package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PresenceStartupTest {
    private class ManualExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        val pending: Int get() = tasks.size

        fun runAll() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    private class Harness(
        var enabled: Boolean = true,
        val prepareResult: () -> Boolean = { true },
    ) {
        val worker = ManualExecutor()
        val main = ManualExecutor()
        var prepares = 0
        var attachAttempts = 0
        var attached = 0
        var attachResult: (String) -> Boolean = { true }
        val activities = mutableListOf<String>()

        val startup = PresenceStartup<String>(
            worker = worker,
            main = main,
            prepare = {
                prepares++
                prepareResult()
            },
            attach = { activity ->
                attachAttempts++
                activities += activity
                attachResult(activity)
            },
            onAttached = { attached++ },
            isEnabled = { enabled },
        )

        fun drain() {
            worker.runAll()
            main.runAll()
        }
    }

    @Test
    fun `disabled startup never prepares the sdk`() {
        val h = Harness(enabled = false)

        h.startup.onActivityAvailable("activity")
        h.drain()

        assertEquals(0, h.prepares)
        assertEquals(0, h.attachAttempts)
        assertFalse(h.startup.isReady)
    }

    @Test
    fun `activity is attached only after preparation finishes`() {
        val h = Harness()

        h.startup.onActivityAvailable("activity")
        assertEquals(1, h.worker.pending)
        assertEquals(0, h.attachAttempts)

        h.worker.runAll()
        assertEquals(0, h.attachAttempts)

        h.main.runAll()
        assertEquals(listOf("activity"), h.activities)
        assertEquals(1, h.attached)
        assertTrue(h.startup.isReady)
    }

    @Test
    fun `newer activity wins while preparation is in flight`() {
        val h = Harness()

        h.startup.onActivityAvailable("first")
        h.startup.onActivityAvailable("second")
        assertEquals(1, h.worker.pending)

        h.drain()

        assertEquals(1, h.prepares)
        assertEquals(listOf("second"), h.activities)
    }

    @Test
    fun `ready sdk attaches later activities without preparing again`() {
        val h = Harness()
        h.startup.onActivityAvailable("first")
        h.drain()

        h.startup.onActivityAvailable("second")
        h.drain()

        assertEquals(1, h.prepares)
        assertEquals(listOf("first", "second"), h.activities)
        assertEquals(2, h.attached)
    }

    @Test
    fun `failed preparation never attaches and is not retried`() {
        val h = Harness(prepareResult = { false })

        h.startup.onActivityAvailable("activity")
        h.drain()
        h.startup.onActivityAvailable("activity")
        h.drain()

        assertEquals(1, h.prepares)
        assertEquals(0, h.attachAttempts)
        assertFalse(h.startup.isReady)
    }

    @Test
    fun `disabling during preparation skips the attach`() {
        val h = Harness()
        h.startup.onActivityAvailable("activity")

        h.enabled = false
        h.drain()

        assertEquals(0, h.attachAttempts)
        assertEquals(0, h.attached)
    }

    @Test
    fun `failed attach allows a later activity to retry`() {
        val h = Harness()
        var fail = true
        h.attachResult = {
            if (fail) {
                fail = false
                false
            } else {
                true
            }
        }

        h.startup.onActivityAvailable("first")
        h.drain()
        h.startup.onActivityAvailable("second")
        h.drain()

        assertEquals(1, h.prepares)
        assertEquals(listOf("first", "second"), h.activities)
        assertEquals(1, h.attached)
    }

    @Test
    fun `the activity hook returns before a blocking preparation completes`() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        val attached = CountDownLatch(1)
        val preparationThread = AtomicReference<String>()
        val worker = Executors.newSingleThreadExecutor()
        val main = Executors.newSingleThreadExecutor()
        val caller = Executors.newSingleThreadExecutor()
        try {
            val startup = PresenceStartup<String>(
                worker = worker,
                main = main,
                prepare = {
                    preparationThread.set(Thread.currentThread().name)
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    true
                },
                attach = {
                    attached.countDown()
                    true
                },
                onAttached = {},
                isEnabled = { true },
            )

            // Future.get fails the test if the hook waits for the blocked preparation.
            caller.submit(Runnable { startup.onActivityAvailable("activity") })
                .get(1, TimeUnit.SECONDS)
            assertTrue(started.await(1, TimeUnit.SECONDS))
            assertEquals(1L, attached.count)
            assertFalse(preparationThread.get() == Thread.currentThread().name)

            release.countDown()
            assertTrue(attached.await(2, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            caller.shutdownNow()
            worker.shutdownNow()
            main.shutdownNow()
        }
    }
}
