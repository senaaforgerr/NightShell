package dev.nightshell.terminal.discord

import java.util.concurrent.Executor

/**
 * Runs the one-time Discord SDK bootstrap ([prepare]) on a worker executor and attaches the latest
 * Activity on [main] only after the SDK is ready. [onActivityAvailable] never blocks: while the
 * SDK is loading, newer Activities replace older ones and the attach happens once loading ends.
 *
 * [A] is the platform Activity token. Keeping it generic lets the JVM tests exercise the ordering
 * without touching Android classes.
 */
class PresenceStartup<A>(
    private val worker: Executor,
    private val main: Executor,
    private val prepare: () -> Boolean,
    private val attach: (A) -> Boolean,
    private val onAttached: () -> Unit,
    private val isEnabled: () -> Boolean,
) {
    private enum class State { IDLE, PREPARING, READY, FAILED }

    private val lock = Any()
    private var state = State.IDLE
    private var activity: A? = null

    val isReady: Boolean
        get() = synchronized(lock) { state == State.READY }

    val hasFailed: Boolean
        get() = synchronized(lock) { state == State.FAILED }

    fun onActivityAvailable(activity: A) {
        if (!isEnabled()) return
        var prepareNow = false
        var attachNow = false
        synchronized(lock) {
            this.activity = activity
            when (state) {
                State.IDLE -> {
                    state = State.PREPARING
                    prepareNow = true
                }
                State.READY -> attachNow = true
                State.PREPARING, State.FAILED -> Unit
            }
        }
        when {
            prepareNow -> worker.execute { prepareSdk() }
            attachNow -> main.execute { attachIfReady() }
        }
    }

    private fun prepareSdk() {
        val prepared = runCatching(prepare).getOrDefault(false)
        main.execute {
            synchronized(lock) { state = if (prepared) State.READY else State.FAILED }
            if (prepared) attachIfReady()
        }
    }

    private fun attachIfReady() {
        val current = synchronized(lock) {
            if (state != State.READY) return
            activity.also { activity = null }
        } ?: return
        if (!isEnabled()) return
        if (attach(current)) onAttached()
    }
}
