/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.zerostudio.idea.environment.EnvironmentBootstrapWorker
import com.zerostudio.idea.environment.EnvironmentInstallWorker
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.utils.executioncommand.TermuxCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class ToolchainInstallOptions(
  val jdkVersion: String,
  val sdkApi: String,
  val buildTools: String,
  val ndkRevision: String,
  val cmakeRevision: String,
  val installGit: Boolean,
  val installSsh: Boolean,
  val applyNdkFix: Boolean,
  val applyCmakePatch: Boolean
)

class ToolchainInstallCoordinator(context: Context) {

  private val appContext = context.applicationContext

  suspend fun install(
    tasks: List<SdkTreeNode>,
    options: ToolchainInstallOptions,
    onProgress: (Float) -> Unit,
    onLog: (String) -> Unit
  ) {
    withContext(Dispatchers.IO) {
      Environment.init(appContext)
      Environment.prepareBaseDirectoriesAsync().join()
    }

    onLog("[jdk] installing OpenJDK ${options.jdkVersion} through Terminal Runtime package environment")
    val bootstrapName = "environment-bootstrap-jdk-${options.jdkVersion}"
    EnvironmentBootstrapWorker.enqueue(
      appContext,
      options.jdkVersion,
      installGit = options.installGit,
      installSsh = options.installSsh
    )
    val bootstrapOk = awaitEnvironmentWork(
      uniqueName = bootstrapName,
      progressKey = null,
      logKey = EnvironmentBootstrapWorker.KEY_LOG,
      onProgress = onProgress,
      onLog = onLog
    )
    check(bootstrapOk) { "OpenJDK ${options.jdkVersion} bootstrap failed. See the terminal environment log." }
    onProgress(0.28f)

    check(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }
    tasks.forEachIndexed { index, node ->
      val uniqueId = "${node.componentType}-${node.revision}"
      onLog("[sdk] installing ${node.name} (${index + 1}/${tasks.size})")
      EnvironmentInstallWorker.enqueue(
        context = appContext,
        name = node.name,
        revision = node.revision,
        url = node.downloadUrl,
        component = node.componentType,
        applyNdkFix = options.applyNdkFix,
        applyCmakePatch = options.applyCmakePatch,
        uniqueId = uniqueId
      )
      val success = awaitEnvironmentWork(
        uniqueName = "environment-install-$uniqueId",
        progressKey = EnvironmentInstallWorker.KEY_PROGRESS,
        logKey = EnvironmentInstallWorker.KEY_LOG,
        onProgress = { progress ->
          onProgress(0.28f + (index + progress) / tasks.size.coerceAtLeast(1) * 0.62f)
        },
        onLog = onLog
      )
      check(success) { "Installation failed for ${node.name}." }
    }

    Environment.init(appContext)
    val sdkRootDirectory = Environment.ANDROID_HOME
    val sdkManager = listOf(
      java.io.File(sdkRootDirectory, "cmdline-tools/latest/bin/sdkmanager"),
      java.io.File(sdkRootDirectory, "cmdline-tools/bin/sdkmanager")
    ).firstOrNull { it.isFile }
      ?: error("Android SDK command-line tools are missing: sdkmanager was not found.")

    val sdkRoot = sdkRootDirectory.absolutePath
    val script = """
      set -eu
      yes | "$sdkManager" --sdk_root="$sdkRoot" --licenses
      yes | "$sdkManager" --sdk_root="$sdkRoot" --install "platforms;android-${options.sdkApi}"
    """.trimIndent()
    onLog("[sdk] installing Android Platform API ${options.sdkApi}")
    val result = TermuxCommand.run(appContext) {
      label("Install Android Platform API ${options.sdkApi}")
      executable("sh")
      args("-c", script)
    }
    check(result.isSuccess) {
      "Android SDK Platform API ${options.sdkApi} installation failed: ${result.stderr}"
    }

    check(java.io.File(sdkRootDirectory, "platforms/android-${options.sdkApi}/android.jar").isFile) {
      "Android SDK Platform API ${options.sdkApi} was not installed correctly."
    }
    check(java.io.File(sdkRootDirectory, "build-tools/${options.buildTools}").isDirectory) {
      "Android Build-Tools ${options.buildTools} was not installed correctly."
    }
    check(java.io.File(sdkRootDirectory, "ndk/${options.ndkRevision}").isDirectory) {
      "Android NDK ${options.ndkRevision} was not installed correctly."
    }
    check(java.io.File(sdkRootDirectory, "cmake/${options.cmakeRevision}").isDirectory) {
      "CMake ${options.cmakeRevision} was not installed correctly."
    }

    check(SdkChecker.verifyRequired()) {
      "Toolchain verification failed. JDK or Android SDK anchor is missing."
    }
    onProgress(1f)
  }

  private suspend fun awaitEnvironmentWork(
    uniqueName: String,
    progressKey: String?,
    logKey: String,
    onProgress: (Float) -> Unit,
    onLog: (String) -> Unit
  ): Boolean {
    var lastLog = ""
    val workManager = WorkManager.getInstance(appContext)

    while (true) {
      val current = withContext(Dispatchers.IO) {
        workManager.getWorkInfosForUniqueWork(uniqueName).get().firstOrNull()
      }

      if (current == null) {
        delay(250)
        continue
      }

      val progress = progressKey?.let { current.progress.getFloat(it, 0f) }
      val log = current.progress.getString(logKey).orEmpty()
      withContext(Dispatchers.Main.immediate) {
        progress?.let(onProgress)
        if (log.isNotBlank() && log != lastLog) {
          lastLog = log
          onLog(log)
        }
      }

      if (current.state.isFinished) {
        current.outputData.getString(logKey)
          ?.takeIf { it.isNotBlank() && it != lastLog }
          ?.let { outputLog ->
            withContext(Dispatchers.Main.immediate) { onLog(outputLog) }
          }
        return current.state == WorkInfo.State.SUCCEEDED
      }

      delay(250)
    }
  }
}
