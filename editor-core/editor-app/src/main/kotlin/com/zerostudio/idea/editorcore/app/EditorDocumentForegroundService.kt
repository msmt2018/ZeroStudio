package com.zerostudio.idea.editorcore.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.load.DocumentLoadProgress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-owned document I/O host. Large-file decoding continues independently of the Activity
 * composition and is surfaced as an ongoing foreground notification while bytes are being read.
 *
 * The returned EditorDocument is transferred to the caller only after decoding and consistency
 * verification have completed. Failed/cancelled loads are cleaned up by DocumentOpenCoordinator
 * and StreamingDocumentLoader; the service owns no document after the result is delivered.
 */
class EditorDocumentForegroundService : Service() {

  inner class LocalBinder : Binder() {
    fun service(): EditorDocumentForegroundService = this@EditorDocumentForegroundService
  }

  private val binder = LocalBinder()
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val openMutex = Mutex()
  private val activeRequests = AtomicInteger(0)
  private val pendingDocumentTransfers = ConcurrentHashMap<com.zerostudio.idea.editor.api.model.DocumentId, EditorDocument>()
  private lateinit var ioHost: EditorAppDocumentIoHost
  private lateinit var notificationManager: NotificationManager

  override fun onCreate() {
    super.onCreate()
    ioHost = EditorAppDocumentIoHost(applicationContext)
    notificationManager = getSystemService(NotificationManager::class.java)
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    ServiceCompat.startForeground(
      this,
      NOTIFICATION_ID,
      buildNotification("准备打开文件", null),
      ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )
    return START_NOT_STICKY
  }

  override fun onBind(intent: Intent?): IBinder = binder

  fun openDocument(uri: Uri): Deferred<DocumentOpenResult> = serviceScope.async {
    activeRequests.incrementAndGet()
    try {
      openMutex.withLock {
        updateNotification("正在读取并解码文件", null)
        val result = ioHost.openUri(uri) { progress ->
          updateNotification(progressLabel(progress), progressPercent(progress))
        }
        when (result) {
          is DocumentOpenResult.Opened -> {
            pendingDocumentTransfers[result.document.id] = result.document
            updateNotification("文件已载入", 100)
          }
          is DocumentOpenResult.Rejected -> updateNotification("文件无法打开：${result.reason}", null)
          is DocumentOpenResult.Failed -> updateNotification(
            "打开失败：${result.cause.javaClass.simpleName}",
            null,
          )
        }
        result
      }
    } finally {
      if (activeRequests.decrementAndGet() == 0) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
      }
    }
  }

  /** Transfers document ownership to the Activity after its result has been received. */
  fun claimDocument(document: EditorDocument) {
    pendingDocumentTransfers.remove(document.id, document)
  }

  override fun onDestroy() {
    pendingDocumentTransfers.values.forEach { document ->
      runCatching { document.close() }
    }
    pendingDocumentTransfers.clear()
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun progressLabel(progress: DocumentLoadProgress): String =
    when (progress.stage.name) {
      "DECODING" -> "正在解码：${progress.bytesRead} 字节"
      "COMPLETED" -> "文件载入完成"
      else -> "正在打开文件：${progress.stage.name.lowercase()}"
    }

  private fun progressPercent(progress: DocumentLoadProgress): Int? {
    val total = progress.totalBytes ?: return null
    if (total <= 0L) return null
    return ((progress.bytesRead.toDouble() / total.toDouble()) * 100.0)
      .toInt()
      .coerceIn(0, 100)
  }

  private fun updateNotification(text: String, percent: Int?) {
    notificationManager.notify(NOTIFICATION_ID, buildNotification(text, percent))
  }

  private fun buildNotification(text: String, percent: Int?): Notification {
    val openIntent = Intent(this, EditorCoreActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
      this,
      0,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val builder = Notification.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle("ZeroStudio：文档处理")
      .setContentText(text)
      .setContentIntent(pendingIntent)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setCategory(Notification.CATEGORY_PROGRESS)
    if (percent == null) {
      builder.setProgress(0, 0, true)
    } else {
      builder.setProgress(100, percent, false)
    }
    return builder.build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      notificationManager.createNotificationChannel(
        NotificationChannel(
          CHANNEL_ID,
          "文档处理",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "显示大文件读取、解码和保存任务进度"
        },
      )
    }
  }

  private companion object {
    const val CHANNEL_ID = "editor_document_work"
    const val NOTIFICATION_ID = 0x5A31
  }
}
