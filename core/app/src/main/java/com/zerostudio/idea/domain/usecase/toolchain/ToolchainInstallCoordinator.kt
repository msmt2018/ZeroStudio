/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.RootfsSessionBootstrapper
import com.zerostudio.idea.terminal.rootfs.RootfsSessionLaunchConfig
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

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
    workingMode: Int,
    backendId: String,
    createSession: suspend (RootfsSessionLaunchConfig) -> TerminalSession,
    onProgress: (Float) -> Unit,
    onLog: (String) -> Unit
  ): TerminalSession {
    require(workingMode in ROOTFS_MODES) { "Onboarding installation requires an Ubuntu or Debian Rootfs mode." }
    require(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }

    TerminalRuntimeBootstrap.ensureInitialized(appContext)
    Environment.init(appContext)
    Rootfs.ensureDevelopmentEnvironment()

    val developmentDirectory = Rootfs.developmentEnvironmentDir
    val successMarker = File(developmentDirectory, ".onboarding-install.done")
    val errorMarker = File(developmentDirectory, ".onboarding-install.error")
    val progressMarker = File(developmentDirectory, ".onboarding-install.progress")
    val installScript = File(developmentDirectory, "onboarding-install.sh")

    withContext(Dispatchers.IO) {
      successMarker.delete()
      errorMarker.delete()
      progressMarker.delete()
      installScript.writeText(
        OnboardingToolchainScriptBuilder.build(
          tasks = tasks,
          options = options,
          successMarker = "/opt/zerostudio/.onboarding-install.done",
          errorMarker = "/opt/zerostudio/.onboarding-install.error",
          progressMarker = "/opt/zerostudio/.onboarding-install.progress"
        )
      )
      check(installScript.isFile && installScript.length() > 0L) {
        "Unable to prepare the onboarding toolchain script."
      }

      if (options.applyCmakePatch) {
        val patchArchive = File(developmentDirectory, "cmake_patches.zip")
        val copied = runCatching {
          appContext.assets.open("data/common/cmake_patches.zip").use { input ->
            patchArchive.outputStream().use { output -> input.copyTo(output) }
          }
          patchArchive.isFile && patchArchive.length() > 0L
        }.getOrDefault(false)
        if (!copied) {
          onLog("WARN: CMake patch archive is not packaged in app assets; optional CMake patches will be skipped.")
          patchArchive.delete()
        }
      }
    }

    onLog("[rootfs] Preparing verified PRoot runtime and Rootfs archive")
    val launch = RootfsSessionBootstrapper(appContext).prepare(
      workingMode = workingMode,
      backendId = backendId,
      rootfsCommand = "/bin/bash /opt/zerostudio/onboarding-install.sh",
      extraEnvironmentOverrides = mapOf(
        "TERMIX_INSTALL_GIT" to if (options.installGit) "1" else "0",
        "TERMIX_INSTALL_SSH" to if (options.installSsh) "1" else "0"
      ),
      onProgress = { progress -> onProgress((progress * 0.22f).coerceIn(0f, 0.22f)) },
      onLog = onLog
    )

    onLog("[terminal] Creating terminal:app SessionService PTY session")
    val session = createSession(launch)
    val deadline = System.currentTimeMillis() + INSTALL_TIMEOUT_MILLIS
    var observedRunning = false
    var stoppedAt: Long? = null
    val sessionCreatedAt = System.currentTimeMillis()

    while (System.currentTimeMillis() < deadline) {
      if (successMarker.isFile) break
      if (errorMarker.isFile) {
        val status = withContext(Dispatchers.IO) { errorMarker.readText().trim() }
        error("Rootfs/toolchain installation failed with status " + status.ifBlank { "unknown" } + ".")
      }

      if (session.isRunning) {
        observedRunning = true
        stoppedAt = null
      } else if (!observedRunning && System.currentTimeMillis() - sessionCreatedAt > SESSION_START_GRACE_MILLIS) {
        error("Terminal PTY session did not start.")
      } else if (observedRunning) {
        stoppedAt = stoppedAt ?: System.currentTimeMillis()
        if (System.currentTimeMillis() - stoppedAt > SESSION_EXIT_GRACE_MILLIS) {
          error("Terminal PTY session exited before writing the installation completion marker.")
        }
      }

      val progress = withContext(Dispatchers.IO) {
        progressMarker.takeIf { it.isFile }?.readText()?.trim()?.toFloatOrNull()
      }
      progress?.let { onProgress(0.22f + it.coerceIn(0f, 1f) * 0.78f) }
      delay(POLL_INTERVAL_MILLIS)
    }

    check(successMarker.isFile) {
      "Rootfs/toolchain installation timed out. The embedded terminal session remains available for inspection."
    }

    val rootfsReady = withContext(Dispatchers.IO) { Rootfs.isFilesDownloaded(workingMode) }
    check(rootfsReady) { "Rootfs bootstrap finished without producing a valid ready marker." }
    check(SdkChecker.verifyRequired()) {
      "Toolchain verification failed. JDK or Android SDK anchor is missing."
    }

    onProgress(1f)
    onLog("[done] Rootfs, SDKMAN JDK, Android SDK, NDK and CMake verified")
    return session
  }

  private companion object {
    const val INSTALL_TIMEOUT_MILLIS = 2 * 60 * 60 * 1000L
    const val SESSION_EXIT_GRACE_MILLIS = 5_000L
    const val SESSION_START_GRACE_MILLIS = 15_000L
    const val POLL_INTERVAL_MILLIS = 300L

    val ROOTFS_MODES = setOf(
      WorkingMode.UBUNTU,
      WorkingMode.UBUNTU_ROOT,
      WorkingMode.DEBIAN,
      WorkingMode.DEBIAN_ROOT
    )
  }
}
