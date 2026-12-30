/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.zerostudio.idea.activities.MainActivity
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeBuildSessionFactory
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class ToolchainInstallTaskSpec(
  @SerializedName("name") val name: String,
  @SerializedName("apiLevel") val apiLevel: String,
  @SerializedName("revision") val revision: String,
  @SerializedName("downloadUrl") val downloadUrl: String,
  @SerializedName("componentType") val componentType: String,
)

class ToolchainInstallWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val gson = Gson()
    val taskJson = inputData.getString(KEY_TASKS_JSON) ?: return failure("Missing install task list.")
    val optionsJson = inputData.getString(KEY_OPTIONS_JSON) ?: return failure("Missing toolchain options.")
    val tasks = runCatching {
      gson.fromJson<List<ToolchainInstallTaskSpec>>(
        taskJson,
        object : TypeToken<List<ToolchainInstallTaskSpec>>() {}.type,
      ).orEmpty().map { spec ->
        SdkTreeNode(
          name = spec.name,
          apiLevel = spec.apiLevel,
          revision = spec.revision,
          downloadUrl = spec.downloadUrl,
          componentType = spec.componentType,
          checkedState = androidx.compose.ui.state.ToggleableState.On,
        )
      }
    }.getOrElse { return failure("Invalid install task payload: ${it.message}") }
    if (tasks.isEmpty()) return failure("SDK manifest returned no installable components.")

    val options = runCatching {
      gson.fromJson(optionsJson, ToolchainInstallOptions::class.java)
    }.getOrElse { return failure("Invalid toolchain options: ${it.message}") }
      ?: return failure("Toolchain options are empty.")

    val selection = OnboardingRuntimeSelection(
      backendId = inputData.getString(KEY_BACKEND_ID) ?: return failure("Missing runtime backend."),
      distroId = inputData.getString(KEY_DISTRO_ID) ?: return failure("Missing Rootfs distribution."),
      versionUrl = inputData.getString(KEY_ROOTFS_URL) ?: return failure("Missing Rootfs catalog URL."),
      rootMode = inputData.getBoolean(KEY_ROOT_MODE, false),
      rootAccessConfirmed = inputData.getBoolean(KEY_ROOT_ACCESS_CONFIRMED, false),
    )

    val buildSessionFactory = TerminalRuntimeBuildSessionFactory(applicationContext)
    val runtimeRepository = try {
      OnboardingRuntimeRepository(applicationContext, buildSessionFactory::create)
    } catch (failure: Exception) {
      return failure(failure.message ?: "Unable to initialize onboarding runtime repository.")
    }

    val stateLock = Any()
    val recentLogs = ArrayDeque<String>()
    var progress = 0f
    var phase = ToolchainDeploymentPhase.PREPARING_RUNTIME
    var downloadedBytes = 0L
    var totalBytes = -1L

    fun progressData() = synchronized(stateLock) {
      workDataOf(
        KEY_PROGRESS to progress,
        KEY_PHASE to phase.name,
        KEY_DOWNLOADED_BYTES to downloadedBytes,
        KEY_TOTAL_BYTES to totalBytes,
        KEY_LOGS to recentLogs.toTypedArray(),
      )
    }

    fun publishProgress() {
      setProgressAsync(progressData())
    }

    fun updateNotification(message: String, percentage: Int? = null) {
      runCatching {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, createNotification(message, percentage))
      }
    }

    return try {
      setForeground(createForegroundInfo())
      ToolchainInstallCoordinator(applicationContext).install(
        tasks = tasks,
        options = options,
        backendId = selection.backendId,
        rootAccessConfirmed = selection.rootAccessConfirmed,
        prepareRootfs = { command, environment, onRootfsProgress, onRootfsStage, onDownload, onRootfsLog ->
          runtimeRepository.prepareRootfs(
            selection = selection,
            rootfsCommand = command,
            extraEnvironmentOverrides = environment,
            callbacks = OnboardingRuntimeCallbacks(
              onProgress = onRootfsProgress,
              onStage = onRootfsStage,
              onDownloadProgress = onDownload,
              onLog = onRootfsLog,
            ),
          )
        },
        isRootfsInstalled = { runtimeRepository.isRootfsInstalled(selection) },
        createBuildSession = runtimeRepository::createBuildSession,
        onProgress = { value ->
          synchronized(stateLock) { progress = value.coerceIn(0f, 1f) }
          publishProgress()
        },
        onPhase = { nextPhase ->
          synchronized(stateLock) {
            phase = nextPhase
            downloadedBytes = 0L
            totalBytes = -1L
          }
          publishProgress()
          updateNotification(nextPhase.label)
        },
        onDownloadProgress = { downloaded, total ->
          synchronized(stateLock) {
            downloadedBytes = downloaded.coerceAtLeast(0L)
            totalBytes = total
          }
          publishProgress()
          val percentage = if (total > 0L) {
            ((downloaded.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
          } else null
          val currentPhaseLabel = synchronized(stateLock) { phase.label }
          updateNotification(
            if (percentage == null) "$currentPhaseLabel · ${formatBytes(downloaded)}"
            else "$currentPhaseLabel · ${formatBytes(downloaded)} / ${formatBytes(total)}",
            percentage,
          )
        },
        onLog = { line ->
          synchronized(stateLock) {
            recentLogs.addLast(line.take(160))
            while (recentLogs.size > MAX_LOG_LINES) recentLogs.removeFirst()
          }
          publishProgress()
        },
      )
      synchronized(stateLock) {
        progress = 1f
        phase = ToolchainDeploymentPhase.READY
      }
      publishProgress()
      updateNotification(ToolchainDeploymentPhase.READY.label, 100)
      Result.success(workDataOf(KEY_PROGRESS to 1f, KEY_PHASE to ToolchainDeploymentPhase.READY.name))
    } catch (cancelled: CancellationException) {
      synchronized(stateLock) { phase = ToolchainDeploymentPhase.CANCELLED }
      publishProgress()
      updateNotification(ToolchainDeploymentPhase.CANCELLED.label)
      throw cancelled
    } catch (failure: Exception) {
      val message = failure.message ?: failure.javaClass.simpleName
      if (failure.isTransientNetworkFailure() && runAttemptCount < MAX_RETRIES) {
        updateNotification("网络中断，等待自动重试")
        Result.retry()
      } else {
        synchronized(stateLock) { phase = ToolchainDeploymentPhase.FAILED }
        publishProgress()
        updateNotification("部署失败：$message")
        Result.failure(workDataOf(KEY_ERROR to message))
      }
    } finally {
      withContext(NonCancellable) {
        runCatching { runtimeRepository.close() }
      }
    }
  }

  override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo()

  private fun createForegroundInfo(): ForegroundInfo {
    val notification = createNotification(ToolchainDeploymentPhase.PREPARING_RUNTIME.label)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      ForegroundInfo(NOTIFICATION_ID, notification)
    }
  }

  private fun createNotification(message: String, percentage: Int? = null): Notification {
    ensureNotificationChannel()
    val intent = Intent(applicationContext, MainActivity::class.java).apply {
      addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    val contentIntent = PendingIntent.getActivity(
      applicationContext,
      NOTIFICATION_ID,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle("ZeroStudio 环境部署")
      .setContentText(message)
      .setStyle(NotificationCompat.BigTextStyle().bigText(message))
      .setContentIntent(contentIntent)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(100, percentage ?: 0, percentage == null)
      .build()
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
      manager.createNotificationChannel(
        NotificationChannel(
          NOTIFICATION_CHANNEL_ID,
          "环境部署",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "ZeroStudio Rootfs 与开发工具链安装进度"
          setShowBadge(false)
        }
      )
    }
  }

  private fun failure(message: String): Result =
    Result.failure(workDataOf(KEY_ERROR to message))

  private fun Throwable.isTransientNetworkFailure(): Boolean =
    this is IOException ||
      this is SocketException ||
      this is SocketTimeoutException ||
      this is UnknownHostException ||
      cause?.isTransientNetworkFailure() == true

  private fun formatBytes(bytes: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
      value /= 1024.0
      unit++
    }
    return String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
  }

  companion object {
    const val UNIQUE_WORK_NAME = "onboarding-toolchain-install"
    const val KEY_PROGRESS = "onboarding.toolchain.progress"
    const val KEY_PHASE = "onboarding.toolchain.phase"
    const val KEY_DOWNLOADED_BYTES = "onboarding.toolchain.downloadedBytes"
    const val KEY_TOTAL_BYTES = "onboarding.toolchain.totalBytes"
    const val KEY_LOGS = "onboarding.toolchain.logs"
    const val KEY_ERROR = "onboarding.toolchain.error"
    const val KEY_REQUESTED_AT = "onboarding.toolchain.requestedAt"
    const val REQUESTED_AT_TAG_PREFIX = "onboarding.toolchain.requestedAt."

    private const val KEY_TASKS_JSON = "onboarding.toolchain.tasks"
    private const val KEY_OPTIONS_JSON = "onboarding.toolchain.options"
    private const val KEY_BACKEND_ID = "onboarding.toolchain.backend"
    private const val KEY_DISTRO_ID = "onboarding.toolchain.distro"
    private const val KEY_ROOTFS_URL = "onboarding.toolchain.rootfsUrl"
    private const val KEY_ROOT_MODE = "onboarding.toolchain.rootMode"
    private const val KEY_ROOT_ACCESS_CONFIRMED = "onboarding.toolchain.rootAccessConfirmed"
    private const val NOTIFICATION_CHANNEL_ID = "zerostudio-toolchain-deployment"
    private const val NOTIFICATION_ID = 7318
    private const val MAX_LOG_LINES = 12
    private const val MAX_RETRIES = 3

    fun enqueue(
      context: Context,
      tasks: List<SdkTreeNode>,
      options: ToolchainInstallOptions,
      selection: OnboardingRuntimeSelection,
    ): UUID {
      require(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }
      val gson = Gson()
      val taskSpecs = tasks.map { node ->
        ToolchainInstallTaskSpec(
          name = node.name,
          apiLevel = node.apiLevel,
          revision = node.revision,
          downloadUrl = node.downloadUrl,
          componentType = node.componentType,
        )
      }
      val requestedAt = System.currentTimeMillis()
      val data = workDataOf(
        KEY_TASKS_JSON to gson.toJson(taskSpecs),
        KEY_OPTIONS_JSON to gson.toJson(options),
        KEY_BACKEND_ID to selection.backendId,
        KEY_DISTRO_ID to selection.distroId,
        KEY_ROOTFS_URL to selection.versionUrl,
        KEY_ROOT_MODE to selection.rootMode,
        KEY_ROOT_ACCESS_CONFIRMED to selection.rootAccessConfirmed,
        KEY_REQUESTED_AT to requestedAt,
      )
      val request = OneTimeWorkRequestBuilder<ToolchainInstallWorker>()
        .setInputData(data)
        .setConstraints(
          Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
        .addTag(UNIQUE_WORK_NAME)
        .addTag("$REQUESTED_AT_TAG_PREFIX$requestedAt")
        .build()
      WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
      return request.id
    }

    fun cancel(context: Context) {
      WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
  }
}
