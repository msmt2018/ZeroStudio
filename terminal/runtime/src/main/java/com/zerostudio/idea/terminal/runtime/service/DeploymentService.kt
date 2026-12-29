package com.zerostudio.idea.terminal.runtime.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentCoordinator
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentLogStore
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentTaskStore
import com.zerostudio.idea.terminal.runtime.deployment.newDeploymentTaskId
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallationEngine
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns the one-shot Rootfs deployment process and all resources created by it.
 *
 * The service delegates download, extraction, transactional activation and
 * distro bootstrap to the existing Workspace installer through
 * RootfsInstallationEngine. The service process is independent from MainActivity.
 */
class DeploymentService : Service() {
    private val snapshotLock = Any()
    private val taskStore by lazy { DeploymentTaskStore(applicationContext) }
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private var snapshot = DeploymentSnapshot()
    private val deploymentLogStore by lazy { DeploymentLogStore(applicationContext) }
    @Volatile
    private var deploymentJob: Job? = null
    @Volatile
    private var foregroundPromoted = false

    private lateinit var coordinator: DeploymentCoordinator
    private lateinit var registry: RootfsRegistry

    private val ipcThread = HandlerThread("terminal-runtime-ipc").apply { start() }
    private val messenger = Messenger(IncomingHandler(ipcThread.looper))

    override fun onCreate() {
        super.onCreate()
        val persisted = runCatching { taskStore.read() }.getOrElse { DeploymentSnapshot() }
        val persistedRequest = runCatching { taskStore.readRequest() }.getOrNull()
        val requestMatchesActiveTask = persistedRequest?.taskId == persisted.taskId
        snapshot = if (persisted.isActive && !requestMatchesActiveTask) {
            persisted.copy(
                revision = persisted.revision + 1L,
                phase = DeploymentPhase.FAILED,
                message = "Deployment cannot resume because its persisted request is missing or mismatched",
                errorCode = "DEPLOYMENT_REQUEST_MISMATCH",
                errorMessage = "The previous deployment process ended without a matching replayable request",
                updatedAtEpochMillis = System.currentTimeMillis(),
            ).also { recovered ->
                runCatching { taskStore.write(recovered) }
                runCatching { taskStore.clearRequest() }
            }
        } else {
            persisted
        }
        if (
            persisted.isTerminal &&
            persisted.taskId != null &&
            persisted.taskId == persistedRequest?.taskId
        ) {
            // The terminal snapshot is the commit point. A leftover request means
            // the process died before deleting the replay input, not that the task
            // should be executed a second time.
            runCatching { taskStore.clearRequest() }
        }
        registry = RootfsRegistry(applicationContext)
        coordinator = DeploymentCoordinator(
            engine = RootfsInstallationEngine(applicationContext),
            taskStore = taskStore,
            registerInstalledRootfs = registry::registerInstalled,
            onLog = { event ->
                runCatching { deploymentLogStore.append(event) }
                updateForegroundNotification(event.phase, event.message)
            },
            initialSnapshot = snapshot,
        )
        RuntimeNotificationFactory.ensureChannel(
            this,
            RuntimeNotificationFactory.DEPLOYMENT_CHANNEL_ID,
            "Rootfs deployment",
        )
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val persistedRequest = runCatching { taskStore.readRequest() }.getOrNull()
        if (persistedRequest != null) {
            val recoveringActiveTask = snapshot.isActive &&
                snapshot.taskId == persistedRequest.taskId
            promoteForeground(
                "Rootfs deployment",
                if (recoveringActiveTask) "Resuming interrupted deployment" else
                    "Recovering a deployment request",
            )
            startDeployment(persistedRequest, resumeExisting = recoveringActiveTask)
            return START_STICKY
        }
        if (intent?.action == ACTION_START) {
            promoteForeground("Deployment service ready", "Waiting for deployment request")
        }
        return if (snapshot.isActive) START_STICKY else START_NOT_STICKY
    }

    override fun onDestroy() {
        deploymentJob?.cancel()
        serviceJob.cancel()
        ipcThread.quitSafely()
        super.onDestroy()
    }

    private fun promoteForeground(title: String, text: String) {
        val notification = RuntimeNotificationFactory.build(
            this,
            RuntimeNotificationFactory.DEPLOYMENT_CHANNEL_ID,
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
        foregroundPromoted = true
    }

    private fun updateForegroundNotification(phase: DeploymentPhase, message: String) {
        if (!foregroundPromoted) return
        promoteForeground("Rootfs deployment · ${phase.name}", message)
    }

    private fun startDeployment(
        request: DeploymentRequest,
        resumeExisting: Boolean = false,
    ): Boolean {
        val current = coordinator.snapshot()
        if (deploymentJob?.isActive == true) return true
        if (current.isActive && !resumeExisting) return true
        if (resumeExisting && current.taskId != request.taskId) return false

        promoteForeground("Rootfs deployment", "Preparing ${request.distribution} ${request.release}")
        val job = serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (resumeExisting) coordinator.resume(request) else coordinator.execute(request)
            } catch (_: CancellationException) {
                // The coordinator persists CANCELLED before propagating cancellation.
            } catch (_: Throwable) {
                // The coordinator persists FAILED with the concrete failure details.
            } finally {
                synchronized(snapshotLock) {
                    snapshot = coordinator.snapshot()
                }
            }
        }
        deploymentJob = job
        job.invokeOnCompletion {
            synchronized(snapshotLock) {
                snapshot = coordinator.snapshot()
            }
            if (foregroundPromoted) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foregroundPromoted = false
            }
            stopSelf()
        }
        return true
    }

    private fun parseDeploymentRequest(bundle: Bundle): DeploymentRequest {
        val rootfsId = bundle.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)
            ?: throw IllegalArgumentException("Missing Rootfs id")
        val installationPath = bundle.getString(RuntimeIpcProtocol.KEY_INSTALLATION_PATH)
            ?: throw IllegalArgumentException("Missing Rootfs installation path")
        return DeploymentRequest(
            taskId = bundle.getString(RuntimeIpcProtocol.KEY_TASK_ID) ?: newDeploymentTaskId(),
            rootfsId = rootfsId,
            distribution = bundle.getString(RuntimeIpcProtocol.KEY_DISTRIBUTION)
                ?: throw IllegalArgumentException("Missing Rootfs distribution"),
            release = bundle.getString(RuntimeIpcProtocol.KEY_RELEASE)
                ?: throw IllegalArgumentException("Missing Rootfs release"),
            architecture = bundle.getString(RuntimeIpcProtocol.KEY_ARCHITECTURE)
                ?: throw IllegalArgumentException("Missing Rootfs architecture"),
            archiveUrl = bundle.getString(RuntimeIpcProtocol.KEY_ARCHIVE_URL)
                ?: throw IllegalArgumentException("Missing Rootfs archive URL"),
            checksumUrl = bundle.getString(RuntimeIpcProtocol.KEY_CHECKSUM_URL),
            expectedSha256 = bundle.getString(RuntimeIpcProtocol.KEY_EXPECTED_SHA256),
            installationDirectory = File(installationPath),
            backendId = bundle.getString(RuntimeIpcProtocol.KEY_BACKEND_ID) ?: "proot",
            rootAccessConfirmed = bundle.getBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, false),
        )
    }

    private fun writeSnapshot(bundle: Bundle, value: DeploymentSnapshot) {
        bundle.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
        bundle.putString(RuntimeIpcProtocol.KEY_PHASE, value.phase.name)
        bundle.putString(RuntimeIpcProtocol.KEY_TASK_ID, value.taskId)
        bundle.putLong(RuntimeIpcProtocol.KEY_REVISION, value.revision)
        bundle.putString(RuntimeIpcProtocol.KEY_MESSAGE, value.message)
        bundle.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, value.errorCode)
        bundle.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, value.errorMessage)
        value.taskId?.let { taskId ->
            val lines = runCatching { deploymentLogStore.readLines(taskId) }
                .getOrDefault(emptyList())
            bundle.putStringArrayList(
                RuntimeIpcProtocol.KEY_DEPLOYMENT_LOG_LINES,
                ArrayList(lines),
            )
        }
        value.progress?.let { progress ->
            progress.completedBytes?.let {
                bundle.putLong(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_BYTES, it)
            }
            progress.totalBytes?.let {
                bundle.putLong(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_BYTES, it)
            }
            progress.completedSteps?.let {
                bundle.putInt(RuntimeIpcProtocol.KEY_PROGRESS_COMPLETED_STEPS, it)
            }
            progress.totalSteps?.let {
                bundle.putInt(RuntimeIpcProtocol.KEY_PROGRESS_TOTAL_STEPS, it)
            }
        }
    }

    private inner class IncomingHandler(looper: android.os.Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo ?: return
            val request = message.data ?: Bundle()
            val response = Message.obtain(null, RuntimeIpcProtocol.MSG_RESULT)
            response.data = Bundle().apply {
                putString(
                    RuntimeIpcProtocol.KEY_REQUEST_ID,
                    request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID),
                )
            }

            when (message.what) {
                RuntimeIpcProtocol.MSG_GET_STATUS -> {
                    val current = coordinator.snapshot()
                    synchronized(snapshotLock) { snapshot = current }
                    writeSnapshot(response.data, current)
                }

                RuntimeIpcProtocol.MSG_START_DEPLOYMENT -> {
                    val deploymentRequest = runCatching { parseDeploymentRequest(request) }
                    if (deploymentRequest.isFailure) {
                        response.what = RuntimeIpcProtocol.MSG_ERROR
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, false)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, RuntimeIpcProtocol.ERROR_INVALID_REQUEST)
                        response.data.putString(
                            RuntimeIpcProtocol.KEY_ERROR_MESSAGE,
                            deploymentRequest.exceptionOrNull()?.message ?: "Invalid deployment request",
                        )
                    } else {
                        val accepted = startDeployment(deploymentRequest.getOrThrow())
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, accepted)
                        writeSnapshot(response.data, coordinator.snapshot())
                    }
                }

                RuntimeIpcProtocol.MSG_CANCEL_DEPLOYMENT -> {
                    val current = coordinator.snapshot()
                    val job = deploymentJob
                    if (current.isActive && job?.isActive == true) {
                        job.cancel()
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                        writeSnapshot(response.data, current)
                    } else {
                        response.what = RuntimeIpcProtocol.MSG_ERROR
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, false)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, RuntimeIpcProtocol.ERROR_INVALID_REQUEST)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, "No active deployment task")
                    }
                }

                else -> {
                    response.what = RuntimeIpcProtocol.MSG_ERROR
                    response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, RuntimeIpcProtocol.ERROR_INVALID_REQUEST)
                }
            }

            runCatching { replyTo.send(response) }
        }
    }

    companion object {
        const val ACTION_START = "com.zerostudio.idea.terminal.runtime.action.START_DEPLOYMENT_SERVICE"
        private const val NOTIFICATION_ID = 7310
    }
}
