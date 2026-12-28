/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.domain.usecase.toolchain

import android.content.Context
import android.os.Build
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import me.zerostudio.rootfscatalog.RootfsCatalog
import me.zerostudio.rootfscatalog.catalog.RootfsArchiveResolver
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

data class OnboardingRuntimeSelection(
  val backendId: String,
  val distroId: String,
  val versionUrl: String,
  val rootMode: Boolean,
  val rootAccessConfirmed: Boolean,
)

data class OnboardingRuntimeCallbacks(
  val onProgress: (Float) -> Unit = {},
  val onStage: (String) -> Unit = {},
  val onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
  val onLog: (String) -> Unit = {},
)

class OnboardingRuntimeRepository(
  context: Context,
  private val buildSessionFactory: (String) -> RuntimeBuildSession,
  private val deploymentClient: TerminalDeploymentClient = TerminalDeploymentClient(context.applicationContext),
) {
  private val applicationContext = context.applicationContext
  private val catalogEntries = RootfsCatalog.load(applicationContext)

  private data class ResolvedArtifact(
    val rootfsId: RootfsId,
    val distribution: String,
    val release: String,
    val architecture: String,
    val archiveUrl: String,
    val checksumUrl: String,
    val archiveFileName: String,
  )

  private fun resolve(selection: OnboardingRuntimeSelection): ResolvedArtifact {
    require(SUPPORTED_BACKENDS.contains(selection.backendId)) {
      "Unsupported terminal backend: ${selection.backendId}"
    }
    require(selection.backendId != "chroot" || selection.rootAccessConfirmed) {
      "Chroot toolchain installation requires explicit Root access confirmation."
    }
    require(selection.versionUrl.isNotBlank()) {
      "No Rootfs catalog version is selected."
    }
    val entry = catalogEntries.firstOrNull { it.url == selection.versionUrl }
      ?: error("The selected Rootfs URL is not present in the installed catalog.")
    val descriptor = RootfsArchiveResolver.resolve(entry.url, Build.SUPPORTED_ABIS)
      ?: error("The selected Rootfs archive is unavailable for this device ABI.")
    check(
      entry.distribution == descriptor.distribution &&
        entry.release == descriptor.release &&
        entry.architecture == descriptor.architecture &&
        entry.profile == descriptor.profile
    ) { "The selected Rootfs catalog metadata does not match its resolved archive descriptor." }
    check(selection.distroId == descriptor.distribution) {
      "The selected Rootfs distribution changed before the workflow started."
    }
    return ResolvedArtifact(
      rootfsId = RootfsId(descriptor.rootfsId),
      distribution = descriptor.distribution,
      release = descriptor.release,
      architecture = descriptor.architecture,
      archiveUrl = descriptor.archiveUrl,
      checksumUrl = descriptor.checksumUrl,
      archiveFileName = descriptor.archiveFileName,
    )
  }

  private suspend fun resolveExpectedSha256(artifact: ResolvedArtifact): String =
    withContext(Dispatchers.IO) {
      val connection = URL(artifact.checksumUrl).openConnection() as HttpURLConnection
      connection.connectTimeout = CHECKSUM_CONNECT_TIMEOUT_MILLIS
      connection.readTimeout = CHECKSUM_READ_TIMEOUT_MILLIS
      connection.instanceFollowRedirects = true
      try {
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) {
          val message = "Unable to retrieve Rootfs checksum manifest: HTTP $responseCode"
          if (responseCode == 408 || responseCode == 429 || responseCode >= 500) {
            throw IOException(message)
          }
          throw IllegalStateException(message)
        }
        val manifest = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        RootfsArchiveResolver.resolveSha256(manifest, artifact.archiveFileName)
          ?: throw IllegalStateException(
            "Rootfs checksum manifest does not contain ${artifact.archiveFileName}"
          )
      } finally {
        connection.disconnect()
      }
    }

  suspend fun isRootfsInstalled(selection: OnboardingRuntimeSelection): Boolean {
    val artifact = resolve(selection)
    return withContext(Dispatchers.IO) {
      RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null
    }
  }

  fun createBuildSession(rootfsId: String): RuntimeBuildSession =
    buildSessionFactory(rootfsId)

  suspend fun prepareRootfs(
    selection: OnboardingRuntimeSelection,
    rootfsCommand: String? = null,
    extraEnvironmentOverrides: Map<String, String> = emptyMap(),
    callbacks: OnboardingRuntimeCallbacks = OnboardingRuntimeCallbacks(),
  ): OnboardingRootfsLaunchConfig {
    val artifact = resolve(selection)
    callbacks.onStage("PREPARING_RUNTIME")
    callbacks.onLog(
      "[runtime] Preparing ${artifact.distribution} ${artifact.release} using ${selection.backendId}"
    )

    val alreadyInstalled = withContext(Dispatchers.IO) {
      RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null
    }
    if (alreadyInstalled) {
      val launch = createLaunchConfig(artifact, selection)
      val environment = launch.environmentOverrides.toMutableMap()
      if (!rootfsCommand.isNullOrBlank()) environment["TERMIX_ROOTFS_COMMAND"] = rootfsCommand
      environment.putAll(extraEnvironmentOverrides)
      callbacks.onProgress(1f)
      callbacks.onStage("ROOTFS_READY")
      callbacks.onLog("[runtime] Reusing verified Rootfs registration; no archive download is required")
      return launch.copy(environmentOverrides = environment)
    }

    val expectedSha256 = resolveExpectedSha256(artifact)
    val request = RuntimeDeploymentRequest(
      rootfsId = artifact.rootfsId,
      distribution = artifact.distribution,
      release = artifact.release,
      architecture = artifact.architecture,
      archiveUrl = artifact.archiveUrl,
      expectedSha256 = expectedSha256,
      backendId = selection.backendId,
      rootAccessConfirmed = selection.backendId == "chroot" && selection.rootAccessConfirmed,
      labels = mapOf("owner" to "onboarding", "profile" to "toolchain-install"),
    )
    val taskId = deploymentClient.start(request)
    try {
      deploymentClient.observe(taskId).collect { snapshot ->
        val percentage = snapshot.progress?.percentage
        val stage = when (snapshot.phase) {
          DeploymentPhase.DOWNLOADING_ROOTFS -> "DOWNLOADING_ROOTFS"
          DeploymentPhase.VERIFYING_ARCHIVE -> "VERIFYING_ROOTFS"
          DeploymentPhase.EXTRACTING_ROOTFS -> "EXTRACTING_ROOTFS"
          DeploymentPhase.INSTALLING_ROOTFS -> "ACTIVATING_ROOTFS"
          DeploymentPhase.INITIALIZING_ENVIRONMENT -> "INITIALIZING_ROOTFS"
          DeploymentPhase.VERIFYING_ROOTFS -> "VERIFYING_ROOTFS_RUNTIME"
          DeploymentPhase.REGISTERING_ROOTFS -> "REGISTERING_ENVIRONMENT"
          DeploymentPhase.COMPLETED -> "ROOTFS_READY"
          DeploymentPhase.FAILED -> "FAILED"
          DeploymentPhase.CANCELLED -> "CANCELLED"
          else -> "PREPARING_RUNTIME"
        }
        callbacks.onStage(stage)
        if (percentage != null) callbacks.onProgress((percentage / 100f).coerceIn(0f, 1f))
        if (snapshot.phase == DeploymentPhase.DOWNLOADING_ROOTFS) {
          val progress = snapshot.progress
          callbacks.onDownloadProgress(
            progress?.completedBytes ?: 0L,
            progress?.totalBytes ?: -1L,
          )
        }
        if (snapshot.message.isNotBlank()) callbacks.onLog(snapshot.message)
        when (snapshot.phase) {
          DeploymentPhase.FAILED -> error(
            snapshot.errorMessage ?: snapshot.message.ifBlank { "Rootfs deployment failed." }
          )
          DeploymentPhase.CANCELLED -> error("Rootfs deployment was cancelled.")
          else -> Unit
        }
      }
    } catch (cancelled: CancellationException) {
      withContext(NonCancellable) {
        runCatching { deploymentClient.cancel(taskId) }
      }
      throw cancelled
    }

    check(withContext(Dispatchers.IO) {
      RootfsRegistry(applicationContext).findInstalled(artifact.rootfsId.value) != null
    }) {
      "Runtime deployment finished without registering the verified Rootfs."
    }

    val launch = createLaunchConfig(artifact, selection)
    val environment = launch.environmentOverrides.toMutableMap()
    if (!rootfsCommand.isNullOrBlank()) environment["TERMIX_ROOTFS_COMMAND"] = rootfsCommand
    environment.putAll(extraEnvironmentOverrides)
    callbacks.onProgress(1f)
    callbacks.onStage("ROOTFS_READY")
    callbacks.onLog("[runtime] Rootfs installed, initialized, integrity-checked and registered")
    return launch.copy(environmentOverrides = environment)
  }

  fun close() {
    deploymentClient.close()
  }

  private fun createLaunchConfig(
    artifact: ResolvedArtifact,
    selection: OnboardingRuntimeSelection,
  ): OnboardingRootfsLaunchConfig {
    val filesDir = applicationContext.filesDir
    val prefix = filesDir.parentFile ?: error("Unable to resolve Terminal PREFIX directory")
    val localBin = File(prefix, "local/bin").apply {
      check(isDirectory || mkdirs()) { "Unable to create Terminal local/bin directory." }
    }
    val localLib = File(prefix, "local/lib").apply {
      check(isDirectory || mkdirs()) { "Unable to create Terminal local/lib directory." }
    }
    val tempDir = File(prefix, "tmp/onboarding-rootfs").apply {
      check(isDirectory || mkdirs()) { "Unable to create Rootfs temporary directory." }
    }
    val hostPath = System.getenv("PATH").orEmpty()
    val linker = if (File("/system/bin/linker64").isFile) {
      "/system/bin/linker64"
    } else {
      "/system/bin/linker"
    }
    val rootMode = selection.rootMode || selection.backendId == "chroot"
    val environment = linkedMapOf(
      "TERMIX_PREFIX" to prefix.absolutePath,
      "TERMIX_ROOTFS_ID" to artifact.rootfsId.value,
      "TERMIX_ROOTFS_DISTRIBUTION" to artifact.distribution,
      "TERMIX_ROOTFS_ARCHIVE" to artifact.archiveFileName,
      "TERMIX_ROOTFS_RUNTIME" to selection.backendId,
      "TERMIX_ROOTFS_ROOT" to if (rootMode) "1" else "0",
      "TERMIX_ROOTFS_HOME" to if (rootMode) "/root" else "/home/zerostudio",
      "PROOT_TMP_DIR" to tempDir.absolutePath,
      "LD_LIBRARY_PATH" to "${filesDir.absolutePath}:${localLib.absolutePath}",
      "LINKER" to linker,
      "PATH" to "/system/bin:/system/xbin:${localBin.absolutePath}:$hostPath",
    )
    return OnboardingRootfsLaunchConfig(
      rootfsId = artifact.rootfsId.value,
      distribution = artifact.distribution,
      archiveFileName = artifact.archiveFileName,
      environmentOverrides = environment,
    )
  }

  private companion object {
    const val CHECKSUM_CONNECT_TIMEOUT_MILLIS = 15_000
    const val CHECKSUM_READ_TIMEOUT_MILLIS = 15_000
    val SUPPORTED_BACKENDS = RootfsRuntimeBackend.available().mapTo(linkedSetOf()) { it.id }
  }
}
