package com.zerostudio.idea.terminal.runtime.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.uproot.UprootBackend
import com.zerostudio.idea.terminal.runtime.command.RuntimeCommandExecutorImpl
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.pty.RuntimePtyControllerImpl
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsLeaseManager
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionProcessFactoryImpl
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionRegistry
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionSupervisor
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Isolated terminal runtime service.
 * Bootstraps its own process environment and waits boundedly during teardown
 * so guest processes, backend mounts and Rootfs leases shut down cleanly.
 */
class TerminalSessionService : Service() {
    private val ipcThread = HandlerThread("terminal-runtime-ipc").apply { start() }
    private val closed = AtomicBoolean(false)
    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var hasBoundClients = false
    private var idleMonitorJob: Job? = null

    private val rootfsRegistry by lazy { RootfsRegistry(applicationContext) }
    private val authorizationProviderDelegate = lazy { RuntimeBackendAuthorizationProvider() }
    private val authorizationProvider by authorizationProviderDelegate
    private val backendRegistry by lazy {
        TerminalBackendRegistry(listOf(ProotBackend(), ProrootBackend(), UprootBackend(), ChrootBackend()))
    }
    private val supervisorDelegate = lazy {
        RuntimeSessionSupervisor(
            rootfsRegistry = rootfsRegistry,
            rootfsLeaseManager = RootfsLeaseManager(File(filesDir, "LinuxSystem")),
            recordStore = RuntimeSessionRegistry(applicationContext),
            processFactory = RuntimeSessionProcessFactoryImpl(
                context = applicationContext,
                backendRegistry = backendRegistry,
                authorizationVerifier = authorizationProvider,
            ),
        )
    }
    private val supervisor by supervisorDelegate
    private val commandExecutorDelegate = lazy { RuntimeCommandExecutorImpl(supervisor) }
    private val commandExecutor by commandExecutorDelegate
    private val commandIpcAdapterDelegate = lazy {
        RuntimeCommandIpcAdapter(commandExecutor, authorizationProvider = authorizationProvider)
    }
    private val commandIpcAdapter by commandIpcAdapterDelegate
    private val ptyControllerDelegate = lazy { RuntimePtyControllerImpl(supervisor) }
    private val ptyController by ptyControllerDelegate
    private val ipcAdapterDelegate = lazy {
        RuntimeSessionIpcAdapter(
            sessions = supervisor,
            ptyController = ptyController,
            rootfsCatalog = rootfsRegistry,
            authorizationProvider = authorizationProvider,
        )
    }
    private val ipcAdapter by ipcAdapterDelegate
    private val messenger by lazy { Messenger(IncomingHandler(ipcThread.looper)) }

    override fun onCreate() {
        super.onCreate()
        TerminalRuntimeBootstrap.attach(applicationContext)
        shutdownScope.launch {
            runCatching { TerminalRuntimeBootstrap.ensureInitialized(applicationContext) }
        }
        RuntimeNotificationFactory.ensureChannel(
            this,
            RuntimeNotificationFactory.SESSION_CHANNEL_ID,
            "Linux terminal sessions",
        )
    }

    override fun onBind(intent: Intent?): IBinder {
        hasBoundClients = true
        idleMonitorJob?.cancel()
        idleMonitorJob = null
        return messenger.binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hasBoundClients = false
        stopWhenIdle()
        return false
    }

    private fun stopWhenIdle() {
        idleMonitorJob?.cancel()
        if (!supervisorDelegate.isInitialized()) {
            stopIdleService()
            return
        }
        idleMonitorJob = lifecycleScope.launch {
            while (!hasBoundClients && supervisor.hasActiveProcesses()) {
                delay(IDLE_CHECK_INTERVAL_MILLIS)
            }
            if (!hasBoundClients) {
                idleMonitorJob = null
                stopIdleService()
            }
        }
    }

    private fun stopIdleService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) {
            promoteForeground("Linux terminal runtime", "Terminal runtime service is available")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (closed.compareAndSet(false, true)) {
            lifecycleScope.cancel()
            ipcThread.quitSafely()
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(DESTROY_GRACE_TIMEOUT_MILLIS) {
                    if (commandIpcAdapterDelegate.isInitialized()) {
                        runCatching { commandIpcAdapter.closeAndJoin() }
                    }
                    if (commandExecutorDelegate.isInitialized()) {
                        runCatching { commandExecutor.shutdown(timeoutMillis = COMMAND_SHUTDOWN_TIMEOUT_MILLIS) }
                    }
                    if (ipcAdapterDelegate.isInitialized()) {
                        runCatching { ipcAdapter.closeAndJoin() }
                    }
                    if (ptyControllerDelegate.isInitialized()) {
                        runCatching { ptyController.close() }
                    }
                    if (supervisorDelegate.isInitialized()) {
                        runCatching { supervisor.closeAndJoin() }
                    }
                    if (authorizationProviderDelegate.isInitialized()) {
                        runCatching { authorizationProvider.close() }
                    }
                }
            }
            shutdownScope.cancel()
        }
        super.onDestroy()
    }

    private fun promoteForeground(title: String, text: String) {
        val notification = RuntimeNotificationFactory.build(
            this,
            RuntimeNotificationFactory.SESSION_CHANNEL_ID,
            title,
            text,
            NOTIFICATION_ID,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            if (closed.get()) return
            when (message.what) {
                RuntimeIpcProtocol.MSG_EXECUTE_COMMAND,
                RuntimeIpcProtocol.MSG_CANCEL_COMMAND -> commandIpcAdapter.handle(message)
                else -> ipcAdapter.handle(message)
            }
        }
    }

    companion object {
        const val ACTION_START = "com.zerostudio.idea.terminal.runtime.action.START"
        private const val NOTIFICATION_ID = 7301
        private const val COMMAND_SHUTDOWN_TIMEOUT_MILLIS = 3_000L
        private const val DESTROY_GRACE_TIMEOUT_MILLIS = 5_000L
        private const val IDLE_CHECK_INTERVAL_MILLIS = 250L
    }
}