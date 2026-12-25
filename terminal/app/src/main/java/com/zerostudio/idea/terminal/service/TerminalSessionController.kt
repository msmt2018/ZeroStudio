package com.zerostudio.idea.terminal.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Activity-independent access to the authoritative terminal SessionService.
 *
 * TerminalSession creation runs on the main thread because the emulator creates
 * its process/handler bridge there. Runtime filesystem preparation remains on IO.
 */
class TerminalSessionController(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val connectionMutex = Mutex()

    @Volatile
    private var binder: SessionService.SessionBinder? = null

    private var serviceConnection: ServiceConnection? = null
    @Volatile private var isBound = false
    private val ownedSessionIds = linkedSetOf<String>()

    suspend fun createSession(
        sessionId: String,
        workingMode: Int,
        client: TerminalSessionClient,
        initialCommand: String? = null,
        environmentOverrides: Map<String, String> = emptyMap(),
        runInitialCommandOnHost: Boolean = false,
        forceRootfsLauncher: Boolean = false,
    ): TerminalSession {
        require(sessionId.isNotBlank()) { "Terminal session id must not be blank" }
        TerminalRuntimeBootstrap.ensureInitialized(appContext)
        val connectedBinder = awaitBinder()
        return withContext(Dispatchers.Main.immediate) {
            connectedBinder.getSession(sessionId) ?: connectedBinder.createSession(
                id = sessionId,
                client = client,
                context = appContext,
                workingMode = workingMode,
                initialCommand = initialCommand,
                environmentOverrides = environmentOverrides,
                runInitialCommandOnHost = runInitialCommandOnHost,
                forceRootfsLauncher = forceRootfsLauncher,
            ).also { ownedSessionIds += sessionId }
        }
    }

    suspend fun launchBackgroundOperation(
        title: String,
        initialText: String,
        operation: suspend ((String, Int?) -> Unit) -> Unit,
    ): String {
        val connected = awaitBinder()
        return withContext(Dispatchers.Main.immediate) {
            connected.launchBackgroundOperation(title, initialText, operation)
        }
    }

    fun getSession(sessionId: String): TerminalSession? =
        binder?.getSession(sessionId)

    fun pauseSession(sessionId: String): Boolean =
        binder?.pauseSession(sessionId) ?: false

    fun resumeSession(sessionId: String): Boolean =
        binder?.resumeSession(sessionId) ?: false

    fun writeToSession(sessionId: String, text: String) {
        require(text.isNotEmpty()) { "Terminal input must not be empty" }
        val session = binder?.getSession(sessionId)
            ?: throw IllegalStateException("Terminal session is not available: $sessionId")
        check(session.isRunning) { "Terminal session is not running: $sessionId" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        session.write(bytes, 0, bytes.size)
    }

    suspend fun terminateSession(sessionId: String) {
        withContext(Dispatchers.Main.immediate) {
            ownedSessionIds.remove(sessionId)
            binder?.terminateSession(sessionId)
        }
    }

    private suspend fun awaitBinder(): SessionService.SessionBinder =
        connectionMutex.withLock {
            binder?.let { return@withLock it }

            val deferred = withContext(Dispatchers.Main.immediate) {
                val result = CompletableDeferred<SessionService.SessionBinder>()
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        val connected = service as? SessionService.SessionBinder
                        if (connected == null) {
                            result.completeExceptionally(
                                IllegalStateException("Terminal SessionService returned an invalid binder")
                            )
                        } else {
                            binder = connected
                            result.complete(connected)
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        binder = null
                    }
                }

                serviceConnection = connection
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, SessionService::class.java),
                )
                val accepted = appContext.bindService(
                    Intent(appContext, SessionService::class.java),
                    connection,
                    Context.BIND_AUTO_CREATE,
                )
                if (!accepted) {
                    serviceConnection = null
                    throw IllegalStateException("Unable to bind Terminal SessionService")
                }
                isBound = true
                result
            }

            try {
                withTimeout(SERVICE_BIND_TIMEOUT_MILLIS) {
                    deferred.await()
                }
            } catch (error: Throwable) {
                withContext(Dispatchers.Main.immediate) {
                    serviceConnection?.let { connection ->
                        if (isBound) runCatching { appContext.unbindService(connection) }
                    }
                    serviceConnection = null
                    isBound = false
                    binder = null
                }
                throw error
            }
        }

    fun terminateSessionAndClose(sessionId: String) {
        ownedSessionIds.remove(sessionId)
        binder?.terminateSession(sessionId)
        close()
    }

    fun detach() {
        ownedSessionIds.clear()
        unbindService()
    }

    override fun close() {
        ownedSessionIds.toList().forEach { sessionId ->
            runCatching { binder?.terminateSession(sessionId) }
        }
        ownedSessionIds.clear()
        unbindService()
    }

    private fun unbindService() {
        val connection = serviceConnection
        if (isBound && connection != null) {
            runCatching { appContext.unbindService(connection) }
        }
        isBound = false
        serviceConnection = null
        binder = null
    }

    private companion object {
        const val SERVICE_BIND_TIMEOUT_MILLIS = 15_000L
    }
}
