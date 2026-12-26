package com.zerostudio.idea.terminal.runtime.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Dedicated process boundary for PRoot and interactive Linux sessions.
 *
 * This service reads only committed Rootfs registry records. The actual PTY
 * process adapter is migrated in a later slice; requests are rejected until
 * that adapter is installed.
 */
class TerminalSessionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registry by lazy { RootfsRegistry(applicationContext) }
    private val messenger = Messenger(IncomingHandler())

    override fun onCreate() {
        super.onCreate()
        RuntimeNotificationFactory.ensureChannel(
            this,
            RuntimeNotificationFactory.SESSION_CHANNEL_ID,
            "Linux terminal sessions",
        )
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) {
            promoteForeground("Linux terminal runtime", "Terminal runtime is available")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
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

    private inner class IncomingHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo ?: return
            val request = message.data ?: Bundle()
            val response = Message.obtain(null, RuntimeIpcProtocol.MSG_RESULT)
            response.data = Bundle().apply {
                putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            }

            when (message.what) {
                RuntimeIpcProtocol.MSG_LIST_ROOTFS -> {
                    val ids = runCatching { registry.listInstalled().map { it.rootfsId } }
                    if (ids.isSuccess) {
                        response.data.putStringArrayList(RuntimeIpcProtocol.KEY_ROOTFS_IDS, ArrayList(ids.getOrThrow()))
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                    } else {
                        response.what = RuntimeIpcProtocol.MSG_ERROR
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, "ROOTFS_REGISTRY_READ_FAILED")
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, ids.exceptionOrNull()?.message)
                    }
                }
                RuntimeIpcProtocol.MSG_START_SESSION -> {
                    val rootfsId = request.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)
                    val rootfs = rootfsId?.let { runCatching { registry.findInstalled(it) }.getOrNull() }
                    if (rootfs == null) {
                        response.what = RuntimeIpcProtocol.MSG_ERROR
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, RuntimeIpcProtocol.ERROR_ROOTFS_NOT_FOUND)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, "No verified installed Rootfs matches the requested id")
                    } else {
                        response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, false)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_CODE, RuntimeIpcProtocol.ERROR_ENGINE_NOT_CONFIGURED)
                        response.data.putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, "PRoot/PTY session adapter has not been migrated yet")
                    }
                }
                RuntimeIpcProtocol.MSG_STOP_SESSION -> {
                    response.data.putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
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
        const val ACTION_START = "com.zerostudio.idea.terminal.runtime.action.START_TERMINAL_SESSION_SERVICE"
        private const val NOTIFICATION_ID = 7311
    }
}
