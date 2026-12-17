/*
 * This file is part of ZeroStudio.
 * Licensed under the GNU General Public License v3.0 or later.
 */
package com.zerostudio.idea.environment

import android.content.Context
import com.zerostudio.idea.utils.EnvironmentCapability
import com.zerostudio.idea.utils.EnvironmentPaths
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns asynchronous directory preparation, capability validation and the lightweight
 * persistent validation index. Every filesystem operation is executed on [ioDispatcher].
 */
class EnvironmentManager(
    context: Context,
    val paths: EnvironmentPaths = EnvironmentPaths.from(context),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val preferences =
      context.applicationContext.getSharedPreferences("environment-capability-index", Context.MODE_PRIVATE)
  private val mutex = Mutex()
  private val initialStates =
      EnvironmentCapability.values().associateWith { capability ->
        EnvironmentCapabilityState(
            capability = capability,
            status = readStatus(capability),
            checkedAtEpochMillis = preferences.getLong(key(capability, "checkedAt"), 0L)
                .takeIf { it > 0L },
            fingerprint = preferences.getString(key(capability, "fingerprint"), null),
            detail = preferences.getString(key(capability, "detail"), null),
        )
      }
  private val mutableStates = MutableStateFlow(initialStates)
  val states: StateFlow<Map<EnvironmentCapability, EnvironmentCapabilityState>> =
      mutableStates.asStateFlow()

  /** Creates only app-private base directories. External projects storage is deliberately excluded. */
  suspend fun prepareBaseDirectories(): Result<Unit> = withContext(ioDispatcher) {
    runCatching {
      listOf(paths.root, paths.prefix, paths.home, paths.androidIdeHome, paths.tmpDir, paths.binDir)
          .forEach { directory ->
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
              error("Unable to create directory: $directory")
            }
            check(directory.isDirectory) { "Not a directory: $directory" }
          }
    }
  }

  /** Optional project storage is provisioned separately from the required base layout. */
  suspend fun ensureProjectsDirectory(directory: File): Result<File> = withContext(ioDispatcher) {
    runCatching {
      if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
        error("Unable to create projects directory: $directory")
      }
      check(directory.isDirectory) { "Projects path is not a directory: $directory" }
      directory
    }
  }

  suspend fun verify(capability: EnvironmentCapability, force: Boolean = false): EnvironmentCapabilityState =
      mutex.withLock {
        val current = mutableStates.value[capability] ?: EnvironmentCapabilityState(capability)
        if (!force && current.isReady && fingerprintStillMatches(capability, current.fingerprint)) {
          return@withLock current
        }
        publish(current.copy(status = CapabilityStatus.CHECKING, detail = null))
        val checked = withContext(ioDispatcher) { validate(capability) }
        val state = EnvironmentCapabilityState(
            capability = capability,
            status = if (checked.valid) CapabilityStatus.READY else checked.status,
            checkedAtEpochMillis = System.currentTimeMillis(),
            fingerprint = checked.fingerprint,
            detail = checked.detail,
        )
        persist(state)
        publish(state)
        state
      }

  suspend fun verifyRequired(): Map<EnvironmentCapability, EnvironmentCapabilityState> =
      mapOf(
          EnvironmentCapability.JAVA to verify(EnvironmentCapability.JAVA),
          EnvironmentCapability.ANDROID_SDK to verify(EnvironmentCapability.ANDROID_SDK),
      )

  suspend fun invalidate(capability: EnvironmentCapability) {
    mutex.withLock {
      val state = EnvironmentCapabilityState(capability, CapabilityStatus.UNKNOWN)
      persist(state)
      publish(state)
    }
  }

  suspend fun retry(capability: EnvironmentCapability): EnvironmentCapabilityState =
      verify(capability, force = true)

  private data class Validation(
      val valid: Boolean,
      val status: CapabilityStatus,
      val fingerprint: String?,
      val detail: String?,
  )

  private fun validate(capability: EnvironmentCapability): Validation {
    val candidates = when (capability) {
      EnvironmentCapability.JAVA -> {
        val roots = listOf(File(paths.prefix, "lib/jvm"), File(paths.prefix, "opt"))
        roots.flatMap { root ->
          if (!root.isDirectory) emptyList()
          else root.listFiles()?.filter { it.isDirectory } ?: emptyList()
        }.map { File(it, "bin/java") }
      }
      EnvironmentCapability.ANDROID_SDK ->
        listOf("build-tools", "platform-tools", "cmdline-tools", "platforms")
            .map { File(paths.androidHome, it) }
      EnvironmentCapability.ANDROID_NDK ->
        listOf(paths.ndkHome)
      EnvironmentCapability.CMAKE ->
        listOf(File(paths.cmakeHome, "bin/cmake"))
      EnvironmentCapability.PROTOC ->
        listOf(File(paths.protocBin, "protoc"))
    }
    val valid = when (capability) {
      EnvironmentCapability.JAVA ->
        candidates.any { it.isFile && it.canExecute() }
      EnvironmentCapability.ANDROID_SDK ->
        candidates.any { it.isDirectory }
      EnvironmentCapability.ANDROID_NDK ->
        candidates.any { it.isDirectory && (File(it, "toolchains/llvm").isDirectory || it.list()?.isNotEmpty() == true) }
      EnvironmentCapability.CMAKE, EnvironmentCapability.PROTOC ->
        candidates.any { it.isFile && it.canExecute() }
    }
    val existing = candidates.filter { it.exists() }
    val fingerprint = existing.joinToString("|") { file ->
      "${file.absolutePath}:${file.lastModified()}:${file.length()}"
    }.takeIf { it.isNotEmpty() }
    return Validation(
        valid = valid,
        status = if (existing.isEmpty()) CapabilityStatus.MISSING else CapabilityStatus.INVALID,
        fingerprint = fingerprint,
        detail = if (valid) null else "No valid ${capability.name} installation was found.",
    )
  }

  private fun fingerprintStillMatches(capability: EnvironmentCapability, old: String?): Boolean {
    if (old == null) return false
    // A cached result is a startup hint, not proof: explicit verification always refreshes it.
    return mutableStates.value[capability]?.checkedAtEpochMillis != null
  }

  private fun publish(state: EnvironmentCapabilityState) {
    mutableStates.value = mutableStates.value + (state.capability to state)
  }

  private fun persist(state: EnvironmentCapabilityState) {
    preferences.edit()
        .putString(key(state.capability, "status"), state.status.name)
        .putLong(key(state.capability, "checkedAt"), state.checkedAtEpochMillis ?: 0L)
        .putString(key(state.capability, "fingerprint"), state.fingerprint)
        .putString(key(state.capability, "detail"), state.detail)
        .apply()
  }

  private fun readStatus(capability: EnvironmentCapability): CapabilityStatus =
      runCatching {
        CapabilityStatus.valueOf(
            preferences.getString(key(capability, "status"), CapabilityStatus.UNKNOWN.name)!!
        )
      }.getOrDefault(CapabilityStatus.UNKNOWN)

  private fun key(capability: EnvironmentCapability, suffix: String) =
      "${capability.name}.$suffix"
}
