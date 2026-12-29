package com.zerostudio.idea.terminal.runtime.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.zerostudio.idea.terminal.runtime.api.DeploymentTaskId
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentApi
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentProgress
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.service.DeploymentService
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

/** Messenger client for the isolated Rootfs deployment service. */
class TerminalDeploymentClient(context: Context) : Closeable, RuntimeDeploymentApi {
    private val appContext = context.applicationContext
    private val connectionMutex = Mutex()
    private val incomingThread = HandlerThread("terminal-deployment-client-ipc").apply { start() }
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<IncomingResponse>>()
    private val incomingMessenger = Messenger(Handler(incomingThread.looper) { message ->
        val data = message.data ?: Bundle()
        val requestId = data.getString(RuntimeIpcProtocol.KEY_REQUEST_ID) ?: return@Handler true
        pendingRequests[requestId]?.complete(IncomingResponse(message.what, Bundle(data)))
        true
    })

    @Volatile private var remoteMessenger: Messenger? = null
    @Volatile private var isBound = false
    @Volatile private var isStarted = false
    @Volatile private var isClosed = false
    @Volatile private var connectionReady: CompletableDeferred<Unit>? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (isClosed || binder == null) {
                connectionReady?.completeExceptionally(IOException("Deployment service returned an empty Binder"))
                return
            }
            remoteMessenger = Messenger(binder)
            connectionReady?.complete(Unit)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remoteMessenger = null
            isStarted = false
            connectionReady = CompletableDeferred()
        }

        override fun onBindingDied(name: ComponentName?) {
            remoteMessenger = null
            isBound = false
            isStarted = false
            connectionReady?.completeExceptionally(IOException("Deployment service binding died"))
            runCatching { appContext.unbindService(this) }
        }

        override fun onNullBinding(name: ComponentName?) {
            remoteMessenger = null
            connectionReady?.completeExceptionally(IOException("Deployment service returned a null binding"))
        }
    }

    suspend fun connect(startForeground: Boolean = false) {
        check(!isClosed) { "TerminalDeploymentClient is closed" }
        connectionMutex.withLock {
            val ready = connectionReady?.takeUnless { it.isCompleted }
                ?: CompletableDeferred<Unit>().also { connectionReady = it }
            withContext(Dispatchers.Main.immediate) {
                val startIntent = Intent(appContext, DeploymentService::class.java)
                    .setAction(DeploymentService.ACTION_START)
                if (startForeground && !isStarted) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appContext.startForegroundService(startIntent)
                    } else {
                        appContext.startService(startIntent)
                    }
                    isStarted = true
                }
                if (!isBound) {
                    val bindIntent = Intent(appContext, DeploymentService::class.java)
                    if (!appContext.bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)) {
                        connectionReady?.completeExceptionally(IOException("Unable to bind Rootfs deployment service"))
                        throw IOException("Unable to bind Rootfs deployment service")
                    }
                    isBound = true
                }
            }
            if (remoteMessenger != null) return
            try {
                withTimeout(CONNECT_TIMEOUT_MILLIS) { ready.await() }
            } catch (timeout: TimeoutCancellationException) {
                throw IOException("Timed out waiting for Rootfs deployment service", timeout)
            }
        }
    }

    override suspend fun start(request: RuntimeDeploymentRequest): DeploymentTaskId {
        val taskId = DeploymentTaskId(UUID.randomUUID().toString())
        val rootfsPath = java.io.File(
            appContext.filesDir,
            "LinuxSystem/${request.rootfsId.value}",
        ).absolutePath
        val response = request(RuntimeIpcProtocol.MSG_START_DEPLOYMENT, startForeground = true) {
            putString(RuntimeIpcProtocol.KEY_TASK_ID, taskId.value)
            putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, request.rootfsId.value)
            putString(RuntimeIpcProtocol.KEY_DISTRIBUTION, request.distribution)
            putString(RuntimeIpcProtocol.KEY_RELEASE, request.release)
            putString(RuntimeIpcProtocol.KEY_ARCHITECTURE, request.architecture)
            putString(RuntimeIpcProtocol.KEY_ARCHIVE_URL, request.archiveUrl)
            putString(RuntimeIpcProtocol.KEY_CHECKSUM_URL, request.checksumUrl)
            putString(RuntimeIpcProtocol.KEY_EXPECTED_SHA256, request.expectedSha256)
            putString(RuntimeIpcProtocol.KEY_INSTALLATION_PATH, rootfsPath)
            putString(RuntimeIpcProtocol.KEY_BACKEND_ID, request.backendId)
            putBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, request.rootAccessConfirmed)
        }
        check(response.getBoolean(RuntimeIpcProtocol.KEY_ACCEPTED)) {
            response.getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE) ?: "Rootfs deployment was not accepted"
        }
        val acceptedTaskId = response.getString(RuntimeIpcProtocol.KEY_TASK_ID)
            ?.takeIf(String::isNotBlank)
            ?: throw IOException("Deployment service accepted the request without a task id")
        // The service is the single deployment owner. If another client already
        // started this serialized task, attach to its durable task id instead of
        // surfacing a duplicate-task error or attempting a second deployment.
        return DeploymentTaskId(acceptedTaskId)
    }

    override suspend fun cancel(taskId: DeploymentTaskId) {
        val current = snapshot()
        require(current.taskId == taskId.value) { "Deployment task is no longer current" }
        require(current.isActive) { "Deployment task is not active" }
        request(RuntimeIpcProtocol.MSG_CANCEL_DEPLOYMENT) {
            putString(RuntimeIpcProtocol.KEY_TASK_ID, taskId.value)
        }
    }

    override suspend fun recover(): List<DeploymentSnapshot> = snapshot().let { current ->
        if (current.taskId == null) emptyList() else listOf(current)
    }

    suspend fun snapshot(): DeploymentSnapshot {
        val response = request(RuntimeIpcProtocol.MSG_GET_STATUS)
        return response.toDeploymentSnapshot()
    }

    override fun observe(taskId: DeploymentTaskId): Flow<DeploymentSnapshot> = observeWithInterval(taskId, DEFAULT_POLL_INTERVAL_MILLIS)

    fun observeWithInterval(taskId: DeploymentTaskId, pollIntervalMillis: Long): Flow<DeploymentSnapshot> =
        flow {
            require(pollIntervalMillis in MIN_POLL_INTERVAL_MILLIS..MAX_POLL_INTERVAL_MILLIS)
            while (coroutineContext.isActive) {
                val current = snapshot()
                if (current.taskId == taskId.value) {
                    emit(current)
                    if (current.isTerminal) break
                } else if (current.taskId != null) {
                    throw IOException("Deployment task changed while observing ${taskId.value}")
                }
                delay(pollIntervalMillis)
            }
        }

    suspend fun disconnect() {
        connectionMutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                if (isBound) {
                    runCatching { appContext.unbindService(serviceConnection) }
                    isBound = false
                }
                remoteMessenger = null
                isStarted = false
                connectionReady = null
            }
        }
    }

    private suspend fun request(
        what: Int,
        startForeground: Boolean = false,
        fill: Bundle.() -> Unit = {},
    ): Bundle {
        connect(startForeground)
        val requestId = UUID.randomUUID().toString()
        val response = CompletableDeferred<IncomingResponse>()
        pendingRequests[requestId] = response
        val message = Message.obtain(null, what)
        message.replyTo = incomingMessenger
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, requestId)
            fill()
        }
        try {
            val remote = remoteMessenger ?: throw IOException("Rootfs deployment service is disconnected")
            remote.send(message)
            val result = withTimeout(REQUEST_TIMEOUT_MILLIS) { response.await() }
            if (result.what == RuntimeIpcProtocol.MSG_ERROR) {
                throw IOException(
                    result.bundle.getString(RuntimeIpcProtocol.KEY_ERROR_CODE).orEmpty() + ": " +
                        result.bundle.getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE).orEmpty(),
                )
            }
            return result.bundle
        } catch (timeout: TimeoutCancellationException) {
            throw IOException("Rootfs deployment request timed out: $what", timeout)
        } catch (remoteError: RemoteException) {
            remoteMessenger = null
            throw IOException("Unable to send Rootfs deployment request: $what", remoteError)
        } finally {
            pendingRequests.remove(requestId)
        }
    }

    private fun Bundle.toDeploymentSnapshot(): DeploymentSnapshot {
        val phase = runCatching {
            DeploymentPhase.valueOf(getString(RuntimeIpcProtocol.KEY_PHASE) ?: DeploymentPhase.IDLE.name)
        }.getOrDefault(DeploymentPhase.FAILED)
        val progress = if (
            containsKey(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_BYTES) ||
            containsKey(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_BYTES) ||
            containsKey(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_STEPS) ||
            containsKey(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_STEPS)
        ) {
            DeploymentProgress(
                completedBytes = getLongOrNull(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_BYTES),
                totalBytes = getLongOrNull(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_BYTES),
                completedSteps = getIntOrNull(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_STEPS),
                totalSteps = getIntOrNull(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_STEPS),
            )
        } else null
        return DeploymentSnapshot(
            taskId = getString(RuntimeIpcProtocol.KEY_TASK_ID),
            revision = getLong(RuntimeIpcProtocol.KEY_REVISION),
            phase = phase,
            progress = progress,
            message = getString(RuntimeIpcProtocol.KEY_MESSAGE).orEmpty(),
            errorCode = getString(RuntimeIpcProtocol.KEY_ERROR_CODE),
            errorMessage = getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE),
            updatedAtEpochMillis = System.currentTimeMillis(),
            logs = getStringArrayList(RuntimeIpcProtocol.KEY_DEPLOYMENT_LOG_LINES).orEmpty(),
        )
    }

    private fun Bundle.getLongOrNull(key: String): Long? = if (containsKey(key)) getLong(key) else null
    private fun Bundle.getIntOrNull(key: String): Int? = if (containsKey(key)) getInt(key) else null

    override fun close() {
        if (isClosed) return
        isClosed = true
        pendingRequests.values.forEach { it.cancel() }
        pendingRequests.clear()
        remoteMessenger = null
        if (isBound) {
            runCatching { appContext.unbindService(serviceConnection) }
            isBound = false
        }
        incomingThread.quitSafely()
    }

    private data class IncomingResponse(val what: Int, val bundle: Bundle)

    private companion object {
        const val CONNECT_TIMEOUT_MILLIS = 15_000L
        const val REQUEST_TIMEOUT_MILLIS = 20_000L
        const val DEFAULT_POLL_INTERVAL_MILLIS = 500L
        const val MIN_POLL_INTERVAL_MILLIS = 100L
        const val MAX_POLL_INTERVAL_MILLIS = 5_000L
    }
}
