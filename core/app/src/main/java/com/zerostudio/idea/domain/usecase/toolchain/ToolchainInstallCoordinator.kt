/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import com.google.gson.annotations.SerializedName
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildPhase
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildTask
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CompletableDeferred
import java.io.ByteArrayOutputStream
import java.io.File

enum class ToolchainDeploymentPhase(val label: String) {
  IDLE("待开始"),
  PREPARING_RUNTIME("准备终端运行时"),
  DOWNLOADING_RUNTIME("下载终端运行时"),
  DOWNLOADING_ROOTFS("下载 Rootfs"),
  DOWNLOADING_CHECKSUM("下载 Rootfs 校验文件"),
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
  @SerializedName("jdkVersion") val jdkVersion: String,
  @SerializedName("sdkApi") val sdkApi: String,
  @SerializedName("buildTools") val buildTools: String,
  @SerializedName("ndkRevision") val ndkRevision: String,
  @SerializedName("cmakeRevision") val cmakeRevision: String,
  @SerializedName("installGit") val installGit: Boolean,
  @SerializedName("installSsh") val installSsh: Boolean,
  @SerializedName("applyNdkFix") val applyNdkFix: Boolean,
  @SerializedName("applyCmakePatch") val applyCmakePatch: Boolean
)

class ToolchainInstallCoordinator(context: Context) {
  private val appContext = context.applicationContext

  suspend fun install(
    tasks: List<SdkTreeNode>,
    options: ToolchainInstallOptions,
    backendId: String,
    rootAccessConfirmed: Boolean,
    prepareRootfs: suspend (String?, Map<String, String>, (Float) -> Unit, (String) -> Unit, (Long, Long) -> Unit, (String) -> Unit) -> OnboardingRootfsLaunchConfig,
    isRootfsInstalled: suspend () -> Boolean,
    createBuildSession: (String) -> RuntimeBuildSession,
    onProgress: (Float) -> Unit,
    onPhase: (ToolchainDeploymentPhase) -> Unit = {},
    onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
    onLog: (String) -> Unit
  ) {
    require(tasks.isNotEmpty()) { "SDK manifest returned no installable components." }
    require(backendId in SUPPORTED_BACKENDS) { "Unsupported terminal backend: $backendId" }
    require(backendId != "chroot" || rootAccessConfirmed) {
      "Chroot toolchain installation requires explicit Root access confirmation."
    }

    withContext(Dispatchers.IO) {
      Environment.init(appContext)
      ensureDevelopmentEnvironment()
    }

    val developmentDirectory = File(
      appContext.filesDir.parentFile ?: error("Unable to resolve application data directory"),
      "dev-environment",
    )
    val installScript = File(developmentDirectory, "onboarding-install.sh")

    withContext(Dispatchers.IO) {
      installScript.writeText(OnboardingToolchainScriptBuilder.build(
        tasks = tasks,
        options = options,
        successMarker = "/opt/zerostudio/.onboarding-install.done",
        errorMarker = "/opt/zerostudio/.onboarding-install.error",
        progressMarker = "/opt/zerostudio/.onboarding-install.progress",
      ))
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
    val rootfsLaunch = prepareRootfs(
      null,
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
            "DOWNLOADING_CHECKSUM" -> ToolchainDeploymentPhase.DOWNLOADING_CHECKSUM
            "VERIFYING_ROOTFS" -> ToolchainDeploymentPhase.VERIFYING_ROOTFS
            "EXTRACTING_ROOTFS" -> ToolchainDeploymentPhase.EXTRACTING_ROOTFS
            "ACTIVATING_ROOTFS" -> ToolchainDeploymentPhase.ACTIVATING_ROOTFS
            "CONFIGURING_APT" -> ToolchainDeploymentPhase.CONFIGURING_APT
            "INSTALLING_BASE_PACKAGES" -> ToolchainDeploymentPhase.INSTALLING_BASE_PACKAGES
            "VERIFYING_ROOTFS_RUNTIME" -> ToolchainDeploymentPhase.VERIFYING_ROOTFS_RUNTIME
            "REGISTERING_ENVIRONMENT" -> ToolchainDeploymentPhase.REGISTERING_ENVIRONMENT
            "ROOTFS_READY" -> ToolchainDeploymentPhase.INITIALIZING_ROOTFS
            else -> ToolchainDeploymentPhase.PREPARING_RUNTIME
          }
        )
      },
      { downloaded, total -> onDownloadProgress(downloaded, total) },
      onLog,
    )

    val rootfsId = RootfsId(rootfsLaunch.rootfsId)
    val buildSession = createBuildSession(rootfsLaunch.rootfsId)
    onPhase(ToolchainDeploymentPhase.INSTALLING_JDK)
    onLog("[runtime-command] Starting headless toolchain installation; no interactive PTY is allocated")

    try {
      val result = coroutineScope {
        val decoders = mapOf(
          RuntimeOutputStream.STDOUT to LineDecoder(),
          RuntimeOutputStream.STDERR to LineDecoder(),
        )
        val terminalEventSeen = CompletableDeferred<Unit>()
        val outputJob: Job = launch(start = CoroutineStart.UNDISPATCHED) {
          buildSession.events.collect { event ->
            if (event is RuntimeBuildEvent.BuildChanged &&
              event.snapshot.phase in setOf(RuntimeBuildPhase.SUCCEEDED, RuntimeBuildPhase.FAILED, RuntimeBuildPhase.CANCELLED)
            ) {
              terminalEventSeen.complete(Unit)
            }
            val output = event as? RuntimeBuildEvent.Output ?: return@collect
            val decoder = decoders[output.event.stream] ?: return@collect
            decoder.accept(output.event.bytes) { line ->
              if (line.startsWith(PROGRESS_PREFIX)) {
                val fraction = line.removePrefix(PROGRESS_PREFIX).toFloatOrNull()
                if (fraction != null && fraction.isFinite()) {
                  val normalized = fraction.coerceIn(0f, 1f)
                  onProgress(0.22f + normalized * 0.78f)
                  onPhase(
                    when {
                      normalized < 0.20f -> ToolchainDeploymentPhase.INSTALLING_JDK
                      normalized < 0.92f -> ToolchainDeploymentPhase.INSTALLING_ANDROID_SDK
                      else -> ToolchainDeploymentPhase.VERIFYING_TOOLCHAIN
                    }
                  )
                } else {
                  onLog("[toolchain] Invalid progress event: $line")
                }
              } else if (line.startsWith(ERROR_PREFIX)) {
                onLog("[toolchain:error] $line")
              } else if (line.isNotBlank()) {
                onLog(line)
              }
            }
          }
        }
        try {
          val snapshot = buildSession.run(
            listOf(
              RuntimeBuildTask(
                id = "onboarding-toolchain-install",
                command = RuntimeCommandRequest(
                  rootfsId = rootfsId,
                  executable = "/bin/bash",
                  arguments = listOf("/opt/zerostudio/onboarding-install.sh"),
                  workingDirectory = rootfsLaunch.environmentOverrides["TERMIX_ROOTFS_HOME"] ?: "/",
                  environment = rootfsLaunch.environmentOverrides,
                  environmentInherit = true,
                  timeoutMillis = INSTALL_TIMEOUT_MILLIS,
                  outputQuotaBytes = MAX_OUTPUT_BYTES,
                  resourcePolicy = RuntimeResourcePolicy(
                    maxConcurrentProcesses = 1,
                    maxOutputBytes = MAX_OUTPUT_BYTES,
                    maxExecutionDurationMillis = INSTALL_TIMEOUT_MILLIS,
                    killProcessTreeOnCancellation = true,
                  ),
                  backendId = backendId,
                  rootAccessConfirmed = rootAccessConfirmed,
                  labels = mapOf(
                    "owner" to "onboarding",
                    "task" to "toolchain-install",
                  ),
                ),
              ),
            ),
          )
          withTimeout(OUTPUT_DRAIN_TIMEOUT_MILLIS) { terminalEventSeen.await() }
          snapshot
        } finally {
          outputJob.cancelAndJoin()
          decoders.values.forEach { decoder ->
            decoder.finish { line -> if (line.isNotBlank()) onLog(line) }
          }
        }
      }

      check(result.phase == RuntimeBuildPhase.SUCCEEDED) {
        result.errorMessage ?: "Runtime toolchain command finished with phase ${result.phase}."
      }
    } catch (cancelled: CancellationException) {
      runCatching { buildSession.cancel() }
      throw cancelled
    } finally {
      buildSession.close()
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
  }

  private fun ensureDevelopmentEnvironment() {
    val prefix = appContext.filesDir.parentFile ?: error("Unable to resolve application data directory")
    val developmentDirectory = File(prefix, "dev-environment")
    listOf("bin", "jdk", "android-sdk", "rustup", "cargo", "gradle", "sdkman", "env.d", "env.d/sessions")
      .forEach { name ->
        val directory = File(developmentDirectory, name)
        check(directory.isDirectory || directory.mkdirs()) {
          "Unable to create shared development directory: $directory"
        }
      }
    val bashrc = File(developmentDirectory, "bashrc")
    if (!bashrc.isFile) {
      bashrc.writeText(
        "if [ -f \"\$HOME/.bashrc\" ]; then . \"\$HOME/.bashrc\"; fi\n" +
          "export SDKMAN_DIR=\"\${SDKMAN_DIR:-/opt/zerostudio/sdkman}\"\n" +
          "if [ -s \"\$SDKMAN_DIR/bin/sdkman-init.sh\" ]; then . \"\$SDKMAN_DIR/bin/sdkman-init.sh\"; fi\n"
      )
    }
  }

  private class LineDecoder {
    private val pending = ByteArrayOutputStream()

    fun accept(bytes: ByteArray, onLine: (String) -> Unit) {
      bytes.forEach { byte ->
        if (byte == NEWLINE.toByte()) {
          onLine(pending.toByteArray().decodeToString().trimEnd('\r'))
          pending.reset()
        } else {
          pending.write(byte.toInt())
        }
      }
    }

    fun finish(onLine: (String) -> Unit) {
      if (pending.size() == 0) return
      onLine(pending.toByteArray().decodeToString().trimEnd('\r'))
      pending.reset()
    }

    private companion object {
      const val NEWLINE = 10
    }
  }

  private companion object {
    const val INSTALL_TIMEOUT_MILLIS = 90L * 60L * 1000L
    const val MAX_OUTPUT_BYTES = 64L * 1024L * 1024L
    const val OUTPUT_DRAIN_TIMEOUT_MILLIS = 5_000L
    const val PROGRESS_PREFIX = "__ZEROSTUDIO_PROGRESS__:"
    const val ERROR_PREFIX = "__ZEROSTUDIO_ERROR__:"
    val SUPPORTED_BACKENDS = RootfsRuntimeBackend.available().mapTo(linkedSetOf()) { it.id }
  }
}
