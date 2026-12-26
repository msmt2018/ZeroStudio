package com.zerostudio.idea.terminal.service

import android.app.*
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process as AndroidProcess
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import com.zerostudio.idea.terminal.resources.drawables
import com.zerostudio.idea.terminal.resources.strings
import com.zerostudio.idea.terminal.App.getTempDir
import com.zerostudio.idea.terminal.crashhandler.CrashHandler
import com.zerostudio.idea.terminal.ui.activities.terminal.MainActivity
import com.zerostudio.idea.terminal.ui.screens.settings.Settings
import com.zerostudio.idea.terminal.ui.screens.terminal.MkSession
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.RootfsLeaseManager
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class SessionService : Service() {
    private data class BackgroundOperation(
        val title: String,
        val text: String,
        val progressPercent: Int?,
    )

    @Volatile private var backgroundOperation: BackgroundOperation? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var backgroundOperationJob: Job? = null
    private var deploymentWakeLock: PowerManager.WakeLock? = null
    private val diagnosticId = Integer.toHexString(System.identityHashCode(this))
    private val sessions = linkedMapOf<String, TerminalSession>()
    private val rootfsLeaseManager by lazy { RootfsLeaseManager(File(filesDir, "LinuxSystem")) }
    private val rootfsLeases = linkedMapOf<String, RootfsLeaseManager.Lease>()
    private val terminatingSessionIds = mutableSetOf<String>()
    private var destroyed = false
    // Ordered list of session IDs for UI display
    val sessionOrder = mutableStateListOf<String>()
    // Map for storing workingMode per session
    val sessionList = mutableMapOf<String, Int>()
    // Observable map for terminal titles - triggers UI recomposition
    val sessionTitles = androidx.compose.runtime.mutableStateMapOf<String, String>()
    // Observable map for custom names - triggers UI recomposition
    val sessionCustomNames = androidx.compose.runtime.mutableStateMapOf<String, String>()
    var currentSession = mutableStateOf(Pair("main",com.zerostudio.idea.terminal.settings.Settings.working_Mode))

    /**
     * Resolve display title with priority chain:
     * 1. User custom name (if set)
     * 2. Terminal OSC title (if non-blank)
     * 3. Fallback to session ID ("main1", etc.)
     */
    fun getDisplayTitle(sessionId: String): String {
        return sessionCustomNames[sessionId]
            ?: sessionTitles[sessionId]?.takeIf { it.isNotBlank() }
            ?: getDefaultSessionName(sessionId)
    }

    private fun getDefaultSessionName(sessionId: String): String {
        val modeName = when (sessionList[sessionId]) {
            WorkingMode.ALPINE -> "alpine"
            WorkingMode.ANDROID -> "android"
            WorkingMode.ALPINE_ROOT -> "alpine (root)"
            WorkingMode.ARCH -> "arch"
            WorkingMode.ARCH_ROOT -> "arch (root)"
            else -> sessionId
        }
        return modeName
    }

    fun getWorkingMode(sessionId: String): Int? {
        return sessionList[sessionId]
    }

    internal fun stopAudioWhenUnused() {
        if (destroyed) return
        val hasLinuxSession = sessions.any { (id, session) ->
            val mode = sessionList[id]
            mode != null && PulseAudioServer.supportsMode(mode) && session.isRunning
        }
        if (!hasLinuxSession) PulseAudioServer.stop()
    }

    fun updateTerminalTitle(sessionId: String, title: String) {
        sessionTitles[sessionId] = title
    }

    fun setCustomName(sessionId: String, name: String) {
        if (name.isBlank()) {
            sessionCustomNames.remove(sessionId)
            com.zerostudio.idea.terminal.settings.Settings.removeCustomSessionName(sessionId)
        } else {
            sessionCustomNames[sessionId] = name
            com.zerostudio.idea.terminal.settings.Settings.setCustomSessionName(sessionId, name)
        }
    }
    private fun cleanupSessionTemp(sessionId: String) {
        runCatching {
            val tmpDir = getTempDir().resolve(sessionId)
            if (tmpDir.exists()) {
                tmpDir.deleteRecursively()
            }
        }.onFailure { it.printStackTrace() }
    }

    inner class SessionBinder : Binder() {
        fun launchBackgroundOperation(
            title: String,
            initialText: String,
            operation: suspend ((String, Int?) -> Unit) -> Unit,
        ): String {
            val operationId = UUID.randomUUID().toString()
            check(backgroundOperationJob?.isActive != true) {
                "Another ZeroStudio deployment task is already running"
            }
            backgroundOperation = BackgroundOperation(title, initialText, null)
            acquireDeploymentWakeLock()
            updateNotification()
            backgroundOperationJob = serviceScope.launch {
                try {
                    operation { text, progress ->
                        serviceScope.launch(Dispatchers.Main.immediate) {
                            backgroundOperation?.let { current ->
                                backgroundOperation = current.copy(
                                    text = text,
                                    progressPercent = progress?.coerceIn(0, 100),
                                )
                                updateNotification()
                            }
                        }
                    }
                    backgroundOperation = null
                    if (sessions.isEmpty()) stopSelf() else updateNotification()
                } catch (cancelled: CancellationException) {
                    backgroundOperation = backgroundOperation?.copy(
                        text = "任务已暂停",
                        progressPercent = 0,
                    )
                    updateNotification()
                    throw cancelled
                } catch (error: Exception) {
                    backgroundOperation = backgroundOperation?.copy(
                        text = "部署失败：${error.message ?: error.javaClass.simpleName}",
                        progressPercent = 100,
                    )
                    updateNotification()
                } finally {
                    backgroundOperationJob = null
                    releaseDeploymentWakeLock()
                }
            }
            return operationId
        }

        fun getService():SessionService{
            return this@SessionService
        }
        fun terminateAllSessions() {
            val activeIds = sessions.keys.toList()
            if (activeIds.isEmpty()) {
                PulseAudioServer.stop()
                updateNotification()
                return
            }
            activeIds.forEach(::terminateSession)
        }
        fun createSession(
            id: String,
            client: TerminalSessionClient,
            context: Context,
            workingMode: Int,
            initialCommand: String? = null,
            environmentOverrides: Map<String, String> = emptyMap(),
            runInitialCommandOnHost: Boolean = false,
            forceRootfsLauncher: Boolean = false,
        ): TerminalSession {
            require(id.isNotBlank()) { "Terminal session id must not be blank" }
            require(id !in sessions) { "Terminal session already exists: $id" }
            val rootfsId = environmentOverrides["TERMIX_ROOTFS_ID"]
                ?: Rootfs.rootfsArtifact(workingMode)?.rootfsId
                ?: if (workingMode == WorkingMode.DEBIAN || workingMode == WorkingMode.DEBIAN_ROOT) {
                    Rootfs.debianArtifact(workingMode)?.rootfsId
                } else {
                    null
                }
            val rootfsLease = rootfsId?.let(rootfsLeaseManager::acquireShared)
            return try {
                MkSession.createSession(
                    context = context.applicationContext,
                    sessionClient = client,
                    session_id = id,
                    workingMode = workingMode,
                    initialCommand = initialCommand,
                    environmentOverrides = environmentOverrides,
                    runInitialCommandOnHost = runInitialCommandOnHost,
                    forceRootfsLauncher = forceRootfsLauncher,
                ).also { session ->
                    sessions[id] = session
                    rootfsLease?.let { lease -> rootfsLeases[id] = lease }
                    sessionOrder.add(id)
                    sessionList[id] = workingMode
                    sessionTitles[id] = ""
                    com.zerostudio.idea.terminal.settings.Settings.getCustomSessionName(id)?.let { name ->
                        sessionCustomNames[id] = name
                    }
                    updateNotification()
                }
            } catch (failure: Throwable) {
                rootfsLease?.close()
                throw failure
            }
        }
        fun getSession(id: String): TerminalSession? {
            return sessions[id]
        }
        fun pauseSession(id: String): Boolean {
            val session = sessions[id] ?: return false
            val pid = session.pid
            if (!session.isRunning || pid <= 0) return false
            return signalProcessTree(pid, OsConstants.SIGSTOP)
        }

        fun resumeSession(id: String): Boolean {
            val session = sessions[id] ?: return false
            val pid = session.pid
            if (!session.isRunning || pid <= 0) return false
            return signalProcessTree(pid, OsConstants.SIGCONT)
        }

        private fun signalProcessTree(pid: Int, signal: Int): Boolean {
            return runCatching {
                Os.kill(-pid, signal)
                true
            }.recoverCatching {
                AndroidProcess.sendSignal(pid, signal)
                true
            }.getOrDefault(false)
        }

        private fun isProcessGroupAlive(pid: Int): Boolean {
            return try {
                Os.kill(-pid, 0)
                true
            } catch (error: android.system.ErrnoException) {
                error.errno != OsConstants.ESRCH
            }
        }

        fun terminateSession(id: String) {
            val session = sessions[id] ?: run {
                rootfsLeases.remove(id)?.close()
                return
            }
            if (!terminatingSessionIds.add(id)) return

            serviceScope.launch(Dispatchers.IO) {
                val pid = session.pid
                val processTreeStopped = if (pid <= 0) {
                    true
                } else {
                    signalProcessTree(pid, OsConstants.SIGKILL)
                    session.finishIfRunning()
                    withTimeoutOrNull(SESSION_TERMINATION_TIMEOUT_MILLIS) {
                        while (isProcessGroupAlive(pid)) {
                            delay(25L)
                        }
                        true
                    } ?: false
                }

                withContext(Dispatchers.Main.immediate) {
                    terminatingSessionIds.remove(id)
                    if (!processTreeStopped) {
                        CrashHandler.event(
                            "SessionService[$diagnosticId].terminateSession timeout id=$id; Rootfs lease retained",
                        )
                        updateNotification()
                        return@withContext
                    }

                    if (sessions[id] === session) sessions.remove(id)
                    rootfsLeases.remove(id)?.close()
                    sessionOrder.remove(id)
                    sessionList.remove(id)
                    stopAudioWhenUnused()
                    sessionTitles.remove(id)
                    sessionCustomNames.remove(id)
                    com.zerostudio.idea.terminal.settings.Settings.removeCustomSessionName(id)
                    cleanupSessionTemp(id)
                    if (sessions.isEmpty()) {
                        CrashHandler.event("SessionService[$diagnosticId].stopSelf reason=last_session_closed")
                        stopSelf()
                    } else {
                        updateNotification()
                    }
                }
            }
        }

        fun getSessionId(session: TerminalSession): String? {
            return sessions.entries.firstOrNull { it.value === session }?.key
        }
    }

    private val binder = SessionBinder()
    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder {
        CrashHandler.event("SessionService[$diagnosticId].onBind")
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        CrashHandler.event("SessionService[$diagnosticId].onUnbind")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        backgroundOperationJob?.cancel()
        releaseDeploymentWakeLock()
        serviceScope.cancel()
        destroyed = true
        CrashHandler.event("SessionService[$diagnosticId].onDestroy sessions=${sessions.size}")
        sessions.keys.toList().forEach { cleanupSessionTemp(it) }
        sessions.forEach { (_, session) ->
            val pid = session.pid
            if (pid > 0) signalProcessTreeForTeardown(pid)
            runCatching { session.finishIfRunning() }
        }
        rootfsLeases.values.forEach { lease -> runCatching { lease.close() } }
        rootfsLeases.clear()
        PulseAudioServer.stop()
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        CrashHandler.event("SessionService[$diagnosticId].onCreate")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createNotificationChannel()
        }
    }

    private fun promoteToForeground() {
        val notification = createNotification()
        CrashHandler.event("SessionService[$diagnosticId].foreground.request")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        CrashHandler.event("SessionService[$diagnosticId].foreground.started")
    }


    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val exit = intent?.action == "ACTION_EXIT"
        CrashHandler.event("SessionService[$diagnosticId].onStartCommand startId=$startId flags=$flags exit=$exit sessions=${sessions.size}")
        when (intent?.action) {
            "ACTION_EXIT" -> {
                backgroundOperationJob?.cancel()
                backgroundOperation = null
                sessions.keys.toList().forEach { cleanupSessionTemp(it) }
                sessions.forEach { (_, session) ->
                    val pid = session.pid
                    if (pid > 0) signalProcessTreeForTeardown(pid)
                    runCatching { session.finishIfRunning() }
                }
                rootfsLeases.values.forEach { lease -> runCatching { lease.close() } }
                rootfsLeases.clear()
                PulseAudioServer.stop()
                CrashHandler.event("SessionService[$diagnosticId].stopSelf reason=notification_exit startId=$startId")
                stopSelf()
            }
            else -> promoteToForeground()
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

        val operation = backgroundOperation
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(operation?.title ?: "Termix")
            .setContentText(operation?.text ?: getNotificationContentText())
            .setSmallIcon(drawables.terminal)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .apply {
                if (operation != null) {
                    val percent = operation.progressPercent
                    if (percent == null) setProgress(0, 0, true)
                    else setProgress(100, percent, false)
                }
            }
            .apply {
                if (operation == null || operation.progressPercent == 100) {
                    addAction(
                        NotificationCompat.Action.Builder(
                            null,
                            "EXIT",
                            exitPendingIntent
                        ).build()
                    )
                }
            }
            .setOngoing(true)
            .build()
    }

    private val CHANNEL_ID = "session_service_channel"
    private val SESSION_TERMINATION_TIMEOUT_MILLIS = 5_000L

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

    @SuppressLint("WakelockTimeout")
    private fun acquireDeploymentWakeLock() {
        if (deploymentWakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        deploymentWakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:ZeroStudioDeployment",
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseDeploymentWakeLock() {
        val wakeLock = deploymentWakeLock ?: return
        if (wakeLock.isHeld) {
            runCatching { wakeLock.release() }
        }
        deploymentWakeLock = null
    }

    private fun signalProcessTreeForTeardown(pid: Int) {
        runCatching { Os.kill(-pid, OsConstants.SIGKILL) }
            .recoverCatching { AndroidProcess.sendSignal(pid, OsConstants.SIGKILL) }
    }

    private fun updateNotification() {
        val notification = createNotification()
        notificationManager.notify(1, notification)
    }

    private fun getNotificationContentText(): String {
        val count = sessions.size
        if (count == 1){
            return "1 session running"
        }
        return "$count sessions running"
    }
}
