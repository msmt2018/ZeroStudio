/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.environment

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.repository.sdkmanager.services.SdkInstallerManager
import com.zerostudio.idea.utils.EnvironmentCapability
import com.zerostudio.idea.utils.EnvironmentPaths
import java.util.concurrent.TimeUnit

/**
 * Durable SDK/JDK component installation. WorkManager owns process-death recovery,
 * exponential retry and cancellation; the installer observes coroutine cancellation.
 */
class EnvironmentInstallWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val name = inputData.getString(KEY_NAME) ?: return Result.failure()
    val revision = inputData.getString(KEY_REVISION).orEmpty()
    val url = inputData.getString(KEY_URL) ?: return Result.failure()
    val component = inputData.getString(KEY_COMPONENT) ?: return Result.failure()

    val node = SdkTreeNode(
        name = name,
        revision = revision,
        downloadUrl = url,
        componentType = component,
    )
    val manager = EnvironmentManager(applicationContext, EnvironmentPaths.from(applicationContext))
    val capability = when (component) {
      "jdk" -> EnvironmentCapability.JAVA
      "ndk" -> EnvironmentCapability.ANDROID_NDK
      "cmake" -> EnvironmentCapability.CMAKE
      "protoc" -> EnvironmentCapability.PROTOC
      else -> EnvironmentCapability.ANDROID_SDK
    }

    return try {
      TerminalRuntimeBootstrap.ensureInitialized(applicationContext)
      manager.prepareBaseDirectories().getOrThrow()
      manager.markPreparing(capability, "Installing $name")
      var latestProgress = 0f
      var latestLog = ""
      val progressLock = Any()
      fun publishProgress() {
        synchronized(progressLock) {
          setProgressAsync(
              workDataOf(KEY_PROGRESS to latestProgress, KEY_LOG to latestLog)
          )
        }
      }
      val installed = SdkInstallerManager.downloadAndInstall(
          context = applicationContext,
          node = node,
          applyNdkFix = inputData.getBoolean(KEY_APPLY_NDK_FIX, true),
          applyCmakePatch = inputData.getBoolean(KEY_APPLY_CMAKE_PATCH, true),
          onProgress = { progress ->
            synchronized(progressLock) { latestProgress = progress }
            publishProgress()
          },
          onLog = { line ->
            synchronized(progressLock) { latestLog = line }
            publishProgress()
          },
      )
      if (!installed) {
        if (runAttemptCount < MAX_RETRIES) return Result.retry()
        manager.markFailed(capability, "SDK installer returned failure for $name")
        return Result.failure()
      }

      val state = manager.verify(capability, force = true)
      if (state.isReady) Result.success()
      else if (runAttemptCount < MAX_RETRIES) Result.retry()
      else Result.failure(workDataOf(KEY_LOG to (state.detail ?: "Post-install validation failed.")))
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (error: Throwable) {
      if (runAttemptCount < MAX_RETRIES) Result.retry()
      else {
        manager.markFailed(capability, error.message ?: error.javaClass.simpleName)
        Result.failure(workDataOf(KEY_LOG to (error.message ?: error.javaClass.simpleName)))
      }
    }
  }

  companion object {
    const val KEY_NAME = "environment.install.name"
    const val KEY_REVISION = "environment.install.revision"
    const val KEY_URL = "environment.install.url"
    const val KEY_COMPONENT = "environment.install.component"
    const val KEY_APPLY_NDK_FIX = "environment.install.applyNdkFix"
    const val KEY_APPLY_CMAKE_PATCH = "environment.install.applyCmakePatch"
    const val KEY_PROGRESS = "environment.install.progress"
    const val KEY_LOG = "environment.install.log"
    private const val MAX_RETRIES = 3

    fun enqueue(
        context: Context,
        name: String,
        revision: String,
        url: String,
        component: String,
        applyNdkFix: Boolean = true,
        applyCmakePatch: Boolean = true,
        uniqueId: String = "$component-$revision",
    ) {
      val constraints = Constraints.Builder()
          .setRequiredNetworkType(NetworkType.CONNECTED)
          .build()
      val request = OneTimeWorkRequestBuilder<EnvironmentInstallWorker>()
          .setInputData(
              workDataOf(
                  KEY_NAME to name,
                  KEY_REVISION to revision,
                  KEY_URL to url,
                  KEY_COMPONENT to component,
                  KEY_APPLY_NDK_FIX to applyNdkFix,
                  KEY_APPLY_CMAKE_PATCH to applyCmakePatch,
              )
          )
          .setConstraints(constraints)
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
          .build()
      WorkManager.getInstance(context.applicationContext)
          .enqueueUniqueWork("environment-install-$uniqueId", ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, uniqueId: String) {
      WorkManager.getInstance(context.applicationContext)
          .cancelUniqueWork("environment-install-$uniqueId")
    }
  }
}
