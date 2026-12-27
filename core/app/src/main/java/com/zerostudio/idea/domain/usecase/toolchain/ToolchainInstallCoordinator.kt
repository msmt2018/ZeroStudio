/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.domain.usecase.toolchain.OnboardingRootfsLaunchConfig
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

enum class ToolchainDeploymentPhase(val label: String) {
  IDLE("待开始"),
  PREPARING_RUNTIME("准备终端运行时"),
  DOWNLOADING_RUNTIME("下载终端运行时"),
  DOWNLOADING_ROOTFS("下载 Rootfs"),
  VERIFYING_ROOTFS("校验 Rootfs"),
  EXTRACTING_ROOTFS("解压 Rootfs"),
  ACTIVATING_ROOTFS("激活 Rootfs 目录与软链接"),
  CONFIGURING_APT("配置 apt 并更新索引"),
  INSTALLING_BASE_PACKAGES("安装 Rootfs 基础软件包"),
  VERIFYING_ROOTFS_RUNTIME("验证 glibc 与系统运行时"),
  REGISTERING_ENVIRONMENT("注册共享开发环境"),
  CREATING_PTY("创建终端会话"),
  INITIALIZING_ROOTFS("初始化 Rootfs"),
  INSTALLING_JDK("安装 JDK"),
  INSTALLING_ANDROID_SDK("安装 Android SDK 工具链"),
  VERIFYING_TOOLCHAIN("验证开发工具链"),
  READY("部署完成"),
  CANCELLED("已暂停"),
  FAILED("部署失败")
}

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
    prepareRootfs: suspend (String?, Map<String, String>, (Float) -> Unit, (String) -> Unit, (Long, Long) -> Unit, (String) -> Unit) -> OnboardingRootfsLaunchConfig,
    isRootfsInstalled: suspend () -> Boolean,
    createSession: suspend (OnboardingRootfsLaunchConfig) -> TerminalSession,
    onProgress: (Float) -> Unit,
    onPhase: (ToolchainDeploymentPhase) -> Unit = {},
    onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
    onLog: (String) -> Unit
  ): TerminalSession {
    require(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }

    withContext(Dispatchers.IO) {
      Environment.init(appContext)
      ensureDevelopmentEnvironment()
    }

    val developmentDirectory = File(appContext.filesDir.parentFile ?: error("Unable to resolve application data directory"), "dev-environment")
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

    onPhase(ToolchainDeploymentPhase.PREPARING_RUNTIME)
    onLog("[rootfs] Preparing the selected terminal runtime and Rootfs archive")
    val launch = prepareRootfs(
      "/bin/bash /opt/zerostudio/onboarding-install.sh",
      mapOf(
        "TERMIX_INSTALL_GIT" to if (options.installGit) "1" else "0",
        "TERMIX_INSTALL_SSH" to if (options.installSsh) "1" else "0",
        "TERMIX_APPLY_CMAKE_PATCH" to if (options.applyCmakePatch) "1" else "0",
      ),
      { progress -> onProgress((progress * 0.22f).coerceIn(0f, 0.22f)) },
      { stage ->
        onPhase(
          when (stage) {
            "DOWNLOADING_RUNTIME" -> ToolchainDeploymentPhase.DOWNLOADING_RUNTIME
            "DOWNLOADING_ROOTFS" -> ToolchainDeploymentPhase.DOWNLOADING_ROOTFS
            "VERIFYING_ROOTFS" -> ToolchainDeploymentPhase.VERIFYING_ROOTFS
            "EXTRACTING_ROOTFS" -> ToolchainDeploymentPhase.EXTRACTING_ROOTFS
            "ACTIVATING_ROOTFS" -> ToolchainDeploymentPhase.ACTIVATING_ROOTFS
            "CONFIGURING_APT" -> ToolchainDeploymentPhase.CONFIGURING_APT
            "INSTALLING_BASE_PACKAGES" -> ToolchainDeploymentPhase.INSTALLING_BASE_PACKAGES
            "VERIFYING_ROOTFS_RUNTIME" -> ToolchainDeploymentPhase.VERIFYING_ROOTFS_RUNTIME
            "REGISTERING_ENVIRONMENT" -> ToolchainDeploymentPhase.REGISTERING_ENVIRONMENT
            "ROOTFS_READY" -> ToolchainDeploymentPhase.CREATING_PTY
            "INITIALIZING_ROOTFS" -> ToolchainDeploymentPhase.INITIALIZING_ROOTFS
            else -> ToolchainDeploymentPhase.PREPARING_RUNTIME
          }
        )
      },
      { downloaded, total -> onDownloadProgress(downloaded, total) },
      onLog,
    )

    onPhase(ToolchainDeploymentPhase.CREATING_PTY)
    onLog("[terminal] Creating Terminal Runtime PTY session")
    val session = createSession(launch)
    onPhase(ToolchainDeploymentPhase.INITIALIZING_ROOTFS)
    val deadline = System.currentTimeMillis() + INSTALL_TIMEOUT_MILLIS
    var observedRunning = false
    var stoppedAt: Long? = null
    val sessionCreatedAt = System.currentTimeMillis()

    while (System.currentTimeMillis() < deadline) {
      val markerState = withContext(Dispatchers.IO) {
        Triple(
          successMarker.isFile,
          errorMarker.takeIf { it.isFile }?.readText()?.trim(),
          progressMarker.takeIf { it.isFile }?.readText()?.trim()?.toFloatOrNull()
        )
      }
      if (markerState.first) break
      markerState.second?.let { status ->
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

      val progress = markerState.third
      progress?.let {
        val normalized = it.coerceIn(0f, 1f)
        onProgress(0.22f + normalized * 0.78f)
        onPhase(
          when {
            normalized < 0.22f -> ToolchainDeploymentPhase.INSTALLING_JDK
            normalized < 0.90f -> ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK
            else -> ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN
          }
        )
      }
      delay(POLL_INTERVAL_MILLIS)
    }

    check(successMarker.isFile) {
      "Rootfs/toolchain installation timed out. The embedded terminal session remains available for inspection."
    }

    val verification = withContext(Dispatchers.IO) {
      isRootfsInstalled() to SdkChecker.verifyRequired()
    }
    check(verification.first) { "Rootfs bootstrap finished without producing a valid ready marker." }
    check(verification.second) {
      "Toolchain verification failed. JDK or Android SDK anchor is missing."
    }

    onProgress(1f)
    onPhase(ToolchainDeploymentPhase.READY)
    onLog("[done] Rootfs, SDKMAN JDK, Android SDK, NDK and CMake verified")
    return session
  }

  private fun ensureDevelopmentEnvironment() {
    val prefix = appContext.filesDir.parentFile ?: error("Unable to resolve application data directory")
    val developmentDirectory = File(prefix, "dev-environment")
    listOf("bin", "jdk", "android-sdk", "rustup", "cargo", "gradle", "sdkman", "env.d", "env.d/sessions")
      .forEach { name ->
        val directory = File(developmentDirectory, name)
        check(directory.isDirectory || directory.mkdirs()) { "Unable to create shared development directory: ${'$'}directory" }
      }
    val bashrc = File(developmentDirectory, "bashrc")
    if (!bashrc.isFile) {
      bashrc.writeText(
        "if [ -f \"${'$'}HOME/.bashrc\" ]; then . \"${'$'}HOME/.bashrc\"; fi\n" +
          "export SDKMAN_DIR=\"${'$'}{SDKMAN_DIR:-/opt/zerostudio/sdkman}\"\n" +
          "if [ -s \"${'$'}SDKMAN_DIR/bin/sdkman-init.sh\" ]; then . \"${'$'}SDKMAN_DIR/bin/sdkman-init.sh\"; fi\n"
      )
    }
  }

  private companion object {
    const val INSTALL_TIMEOUT_MILLIS = 90L * 60L * 1000L
    const val SESSION_START_GRACE_MILLIS = 15_000L
    const val SESSION_EXIT_GRACE_MILLIS = 10_000L
    const val POLL_INTERVAL_MILLIS = 500L
  }
}
