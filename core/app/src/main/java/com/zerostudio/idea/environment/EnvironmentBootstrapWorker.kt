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
import com.zerostudio.idea.utils.EnvironmentCapability
import com.zerostudio.idea.utils.EnvironmentPaths
import com.zerostudio.idea.utils.executioncommand.TermuxCommand
import java.util.concurrent.TimeUnit

/** Durable package-manager bootstrap for Termux prerequisites and the selected JDK. */
class EnvironmentBootstrapWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val version = inputData.getString(KEY_JDK_VERSION)?.takeIf { it.matches(Regex("[0-9]+")) }
        ?: return Result.failure()
    val installGit = inputData.getBoolean(KEY_INSTALL_GIT, false)
    val installSsh = inputData.getBoolean(KEY_INSTALL_SSH, false)
    val manager = EnvironmentManager(applicationContext, EnvironmentPaths.from(applicationContext))

    return try {
      TerminalRuntimeBootstrap.ensureInitialized(applicationContext)
      manager.prepareBaseDirectories().getOrThrow()
      manager.markPreparing(EnvironmentCapability.JAVA, "Installing OpenJDK $version")
      val packages = mutableListOf(
          "bash", "curl", "wget", "jq", "tar", "unzip", "p7zip", "xz-utils",
          "patch", "sed", "grep", "coreutils", "findutils", "diffutils",
          "openjdk-$version",
      )
      if (installGit) packages += "git"
      if (installSsh) packages += "openssh"

      val result = TermuxCommand.run(applicationContext) {
        executable("sh")
        args("-c", "pkg update -y && pkg upgrade -y && pkg install -y ${packages.joinToString(" ")}")
      }
      setProgress(workDataOf(KEY_LOG to (result.stdout + "\n" + result.stderr).takeLast(4000)))
      if (!result.isSuccess) {
        if (runAttemptCount < MAX_RETRIES) return Result.retry()
        manager.markFailed(EnvironmentCapability.JAVA, "Termux package bootstrap failed (${result.exitCode}).")
        return Result.failure(workDataOf(KEY_LOG to "Termux package bootstrap failed (${result.exitCode})."))
      }

      val javaState = manager.verify(EnvironmentCapability.JAVA, force = true)
      if (javaState.isReady) Result.success()
      else if (runAttemptCount < MAX_RETRIES) Result.retry()
      else Result.failure(workDataOf(KEY_LOG to (javaState.detail ?: "JDK validation failed.")))
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (error: Throwable) {
      if (runAttemptCount < MAX_RETRIES) Result.retry()
      else {
        manager.markFailed(EnvironmentCapability.JAVA, error.message ?: error.javaClass.simpleName)
        Result.failure(workDataOf(KEY_LOG to (error.message ?: error.javaClass.simpleName)))
      }
    }
  }

  companion object {
    const val KEY_JDK_VERSION = "environment.bootstrap.jdkVersion"
    const val KEY_INSTALL_GIT = "environment.bootstrap.git"
    const val KEY_INSTALL_SSH = "environment.bootstrap.ssh"
    const val KEY_LOG = "environment.bootstrap.log"
    private const val MAX_RETRIES = 3

    fun enqueue(context: Context, jdkVersion: String, installGit: Boolean, installSsh: Boolean) {
      val request = OneTimeWorkRequestBuilder<EnvironmentBootstrapWorker>()
          .setInputData(
              workDataOf(
                  KEY_JDK_VERSION to jdkVersion,
                  KEY_INSTALL_GIT to installGit,
                  KEY_INSTALL_SSH to installSsh,
              )
          )
          .setConstraints(
              Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
          )
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
          .build()
      WorkManager.getInstance(context.applicationContext)
          .enqueueUniqueWork("environment-bootstrap-jdk-$jdkVersion", ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, jdkVersion: String) {
      WorkManager.getInstance(context.applicationContext)
          .cancelUniqueWork("environment-bootstrap-jdk-$jdkVersion")
    }
  }
}
