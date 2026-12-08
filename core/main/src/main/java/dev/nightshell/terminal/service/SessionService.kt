package dev.nightshell.terminal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import dev.nightshell.resources.drawables
import dev.nightshell.terminal.discord.DiscordPresenceController
import dev.nightshell.settings.Settings
import dev.nightshell.terminal.ui.activities.terminal.MainActivity
import dev.nightshell.terminal.ui.screens.terminal.CustomSessions
import dev.nightshell.terminal.ui.screens.terminal.MkSession
import dev.nightshell.terminal.ui.screens.terminal.PendingCommand
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient

enum class SessionStatus {
    RUNNING,
    EXITED,
}

class SessionService : Service() {
    private val sessions = LinkedHashMap<String, TerminalSession>()
    private val pendingCommands = HashMap<String, PendingCommand?>()
    val sessionList = mutableStateMapOf<String, Int>()
    val sessionOrder = mutableStateListOf<String>()
    val sessionStatus = mutableStateMapOf<String, SessionStatus>()

    private var discordSessionActive = false

    private val initialMode = CustomSessions.resolveDefaultSession()
    var currentSession = mutableStateOf(
        Pair(initialMode.second?.name ?: "Session 1", initialMode.first)
    )
    var currentCustomSession = initialMode.second

    inner class SessionBinder : Binder() {
        fun getService(): SessionService = this@SessionService

        fun terminateAllSessions() {
            sessions.values.forEach { it.finishIfRunning() }
            sessions.clear()
            pendingCommands.clear()
            sessionList.clear()
            sessionStatus.clear()
            sessionOrder.clear()
            currentSession.value = Pair("", Settings.working_Mode)
            updateNotification()
            syncDiscordPresence()
        }

        fun createSession(
            id: String,
            client: TerminalSessionClient,
            workingMode: Int,
            pendingCommand: PendingCommand? = null
        ): TerminalSession {
            sessions[id]?.let { return it }
            return MkSession.createSession(
                context = this@SessionService,
                sessionClient = client,
                sessionId = id,
                workingMode = workingMode,
                pendingCommand = pendingCommand
            ).also {
                it.mSessionName = id
                sessions[id] = it
                sessionList[id] = workingMode
                pendingCommands[id] = pendingCommand
                sessionStatus[id] = SessionStatus.RUNNING
                if (!sessionOrder.contains(id)) {
                    sessionOrder.add(id)
                }
                if (currentSession.value.first.isBlank()) {
                    currentSession.value = Pair(id, workingMode)
                }
                updateNotification()
                syncDiscordPresence()
            }
        }

        fun restartSession(id: String, client: TerminalSessionClient): TerminalSession? {
            val old = sessions[id] ?: return null
            old.finishIfRunning()

            val mode = sessionList[id] ?: Settings.working_Mode
            val pending = pendingCommands[id]
            val session = MkSession.createSession(
                context = this@SessionService,
                sessionClient = client,
                sessionId = id,
                workingMode = mode,
                pendingCommand = pending
            )
            session.mSessionName = id
            sessions[id] = session
            sessionList[id] = mode
            pendingCommands[id] = pending
            sessionStatus[id] = SessionStatus.RUNNING
            updateNotification()
            syncDiscordPresence()
            return session
        }

        fun getSession(id: String): TerminalSession? = sessions[id]

        fun idOf(session: TerminalSession): String? =
            sessions.entries.firstOrNull { it.value === session }?.key

        fun nextSessionId(): String {
            var index = 1
            while (sessionList.containsKey("Session $index") || sessions.containsKey("Session $index")) {
                index++
            }
            return "Session $index"
        }

        fun uniqueSessionId(preferred: String): String {
            val base = preferred.trim()
            if (base.isEmpty()) return nextSessionId()
            if (!sessions.containsKey(base)) return base

            var index = 2
            while (sessions.containsKey("$base ($index)")) {
                index++
            }
            return "$base ($index)"
        }

        fun renameSession(oldId: String, newId: String): Boolean {
            val trimmed = newId.trim()
            if (trimmed.isEmpty()) return false
            if (trimmed == oldId) return true
            if (sessions.containsKey(trimmed)) return false

            val session = sessions.remove(oldId) ?: return false
            val mode = sessionList.remove(oldId) ?: Settings.working_Mode
            val status = sessionStatus.remove(oldId) ?: SessionStatus.RUNNING
            val pending = pendingCommands.remove(oldId)

            sessions[trimmed] = session
            sessionList[trimmed] = mode
            sessionStatus[trimmed] = status
            pendingCommands[trimmed] = pending
            session.mSessionName = trimmed

            val idx = sessionOrder.indexOf(oldId)
            if (idx != -1) {
                sessionOrder[idx] = trimmed
            } else {
                sessionOrder.add(trimmed)
            }

            if (currentSession.value.first == oldId) {
                currentSession.value = Pair(trimmed, mode)
            }
            return true
        }

        fun moveSession(fromIndex: Int, toIndex: Int) {
            if (fromIndex in sessionOrder.indices && toIndex in sessionOrder.indices && fromIndex != toIndex) {
                val item = sessionOrder.removeAt(fromIndex)
                sessionOrder.add(toIndex, item)
            }
        }

        fun sortSessions(ascending: Boolean = true) {
            val sorted = if (ascending) sessionOrder.sorted() else sessionOrder.sortedDescending()
            sessionOrder.clear()
            sessionOrder.addAll(sorted)
        }

        fun terminateSession(id: String, stopIfEmpty: Boolean = true) {
            sessions[id]?.apply {
                if (emulator != null) {
                    finishIfRunning()
                }
            }
            sessions.remove(id)
            sessionList.remove(id)
            sessionStatus.remove(id)
            pendingCommands.remove(id)
            sessionOrder.remove(id)

            if (currentSession.value.first == id) {
                val fallback = sessionOrder.firstOrNull()
                currentSession.value = if (fallback != null) {
                    Pair(fallback, sessionList[fallback] ?: Settings.working_Mode)
                } else {
                    Pair("", Settings.working_Mode)
                }
            }

            updateNotification()
            syncDiscordPresence()
            if (sessions.isEmpty() && stopIfEmpty) {
                stopSelf()
            }
        }

        fun markSessionFinished(session: TerminalSession) {
            val id = idOf(session) ?: return
            sessionStatus[id] = SessionStatus.EXITED
            updateNotification()
            syncDiscordPresence()
        }

        fun refreshSessionStatus() {
            for ((id, session) in sessions) {
                sessionStatus[id] = if (session.isRunning) {
                    SessionStatus.RUNNING
                } else {
                    SessionStatus.EXITED
                }
            }
            syncDiscordPresence()
        }
    }

    private val binder = SessionBinder()
    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        sessions.values.forEach { it.finishIfRunning() }
        if (discordSessionActive) {
            discordSessionActive = false
            DiscordPresenceController.onSessionEnded()
        }
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createNotificationChannel()
        }
        val notification = createNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "ACTION_EXIT") {
            sessions.values.forEach { it.finishIfRunning() }
            if (discordSessionActive) {
                discordSessionActive = false
                DiscordPresenceController.onSessionEnded()
            }
            stopSelf()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val exitIntent = Intent(this, SessionService::class.java).apply {
            action = "ACTION_EXIT"
        }
        val exitPendingIntent = PendingIntent.getService(
            this, 1, exitIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NightShell")
            .setContentText(getNotificationContentText())
            .setSmallIcon(drawables.terminal)
            .setContentIntent(pendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    null,
                    "EXIT",
                    exitPendingIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    private val CHANNEL_ID = "session_service_channel"

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Session Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notification for Terminal Service"
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun syncDiscordPresence() {
        val runningId = sessionOrder.firstOrNull { sessionStatus[it] == SessionStatus.RUNNING }
        if (runningId != null && !discordSessionActive) {
            discordSessionActive = true
            val mode = sessionList[runningId] ?: Settings.working_Mode
            DiscordPresenceController.onSessionStarted(System.currentTimeMillis() / 1000, mode)
        } else if (runningId == null && discordSessionActive) {
            discordSessionActive = false
            DiscordPresenceController.onSessionEnded()
        }
    }

    private fun updateNotification() {
        val notification = createNotification()
        notificationManager.notify(1, notification)
    }

    private fun getNotificationContentText(): String {
        val count = sessionStatus.count { it.value == SessionStatus.RUNNING }
        return if (count == 1) "1 session running" else "$count sessions running"
    }
}
