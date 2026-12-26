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
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentTaskStore
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol

/**
 * Dedicated process boundary for one-shot Rootfs deployment.
 *
 * The deployment engine is deliberately not fabricated here. Until the existing
 * download/extract/install pipeline is migrated behind DeploymentEngine, start
 * requests fail explicitly instead of reporting false progress or success.
 */
class DeploymentService : Service() {
    private val snapshotLock = Any()
    private val taskStore by lazy { DeploymentTaskStore(applicationContext) }
    private var snapshot = DeploymentSnapshot()

    private val ipcThread = HandlerThread("terminal-runtime-ipc").apply { start() }
    private val messenger = Messenger(IncomingHandler(ipcThread.looper))

    override fun onCreate() {
        super.onCreate()
        val persisted = runCatching { taskStore.read() }.getOrElse { DeploymentSnapshot() }
        snapshot = if (persisted.isActive) {
            persisted.copy(
                revision = persisted.revision + 1L,
                phase = DeploymentPhase.FAILED,
                message = "Deployment interrupted because the deployment process was restarted",
                errorCode = "DEPLOYMENT_PROCESS_RESTARTED",
                errorMessage = "The previous deployment process ended before committing a terminal state",
                updatedAtEpochMillis = System.currentTimeMillis(),
            ).also { recovered -> runCatching { taskStore.write(recovered) } }
        } else {
            persisted
        }
        RuntimeNotificationFactory.ensureChannel(
            this,
            RuntimeNotificationFactory.DEPLOYMENT_CHANNEL_ID,
            "Rootfs deployment",
        )
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) {
            promoteForeground("Deployment service ready", "Waiting for deployment request")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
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
    }

    private inner class IncomingHandler(looper: android.os.Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo ?: return
            val request = message.data ?: Bundle()
            val response = Message.obtain(null, RuntimeIpcProtocol.MSG_RESULT)
            response.data = Bundle().apply {
                putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            }

            when (message.what) {
                RuntimeIpcProtocol.MSG_GET_STATUS -> {
                    val current = synchronized(snapshotLock) { snapshot }
                    response.data.putString(RuntimeIpcProtocol.KEY_PHASE, current.phase.name)
                    response.data.putString(RuntimeIpcProtocol.KEY_TASK_ID, current.taskId)
                    response.data.putLong(RuntimeIpcProtocol.KEY_REVISION, current.revision)
                    response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, current.errorCode)
                    response.data.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, current.errorMessage)
                    response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                }
                RuntimeIpcProtocol.MSG_START_DEPLOYMENT -> {
                    response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, false)
                    response.data.putString(
                        RuntimeIpcProtocol.KEY_ERROR_CODE,
                        RuntimeIpcProtocol.ERROR_ENGINE_NOT_CONFIGURED,
                    )
                    response.data.putString(
                        RuntimeIpcProtocol.KEY_ERROR_MESSAGE,
                        "Deployment engine migration has not been connected yet",
                    )
                }
                RuntimeIpcProtocol.MSG_CANCEL_DEPLOYMENT -> {
                    response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, false)
                    response.data.putString(
                        RuntimeIpcProtocol.KEY_ERROR_CODE,
                        RuntimeIpcProtocol.ERROR_INVALID_REQUEST,
                    )
                    response.data.putString(
                        RuntimeIpcProtocol.KEY_ERROR_MESSAGE,
                        "There is no active deployment engine to cancel",
                    )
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
