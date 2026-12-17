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
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
  private val appContext = context.applicationContext
  private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    appContext.getSharedPreferences("environment-capability-index", Context.MODE_PRIVATE)
  }
  private val mutableStates =
      MutableStateFlow(
          EnvironmentCapability.values().associateWith { EnvironmentCapabilityState(it) }
      )
  val states: StateFlow<Map<EnvironmentCapability, EnvironmentCapabilityState>> =
      mutableStates.asStateFlow()

  /** Restore cached capability metadata without trusting it as a fresh validation result. */
  suspend fun loadPersistedIndex() {
    val restored = withContext(ioDispatcher) {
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
    }
    mutableStates.value = mutableStates.value + restored
  }

  private val capabilityMutexes = ConcurrentHashMap<EnvironmentCapability, Mutex>()
  private fun mutexFor(capability: EnvironmentCapability) =
      capabilityMutexes.getOrPut(capability) { Mutex() }
  /** Creates only app-private base directories. External projects storage is deliberately excluded. */
  suspend fun prepareBaseDirectories(): Result<Unit> = withContext(ioDispatcher) {
    runCatching {
      listOf(
          paths.root,
          paths.prefix,
          paths.home,
          paths.androidIdeHome,
          paths.tmpDir,
          paths.binDir,
          paths.libDir,
      )
          .forEach { directory ->
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
              error("Unable to create directory: $directory")
            }
            check(directory.isDirectory) { "Not a directory: $directory" }
          }
    }
  }

  /** Compatibility name for callers migrating to the explicit async directory API. */
  suspend fun prepareDirectoriesAsync(): Result<Unit> = prepareBaseDirectories()

  /** Optional project storage is provisioned separately from the required base layout. */
  suspend fun ensureProjectsDirectoryAsync(directory: File): Result<File> =
      ensureProjectsDirectory(directory)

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
      mutexFor(capability).withLock {
        val current = mutableStates.value[capability] ?: EnvironmentCapabilityState(capability)
        // Persisted READY is only a display/cache hint. Every explicit verification
        // re-reads the filesystem so removed or replaced toolchains are detected.
        publish(current.copy(status = CapabilityStatus.CHECKING, detail = null))
        val checked = withContext(ioDispatcher) { validate(capability) }
        val state = EnvironmentCapabilityState(
            capability = capability,
            status = if (checked.valid) CapabilityStatus.READY else checked.status,
            checkedAtEpochMillis = System.currentTimeMillis(),
            fingerprint = checked.fingerprint,
            detail = checked.detail,
        )
        withContext(ioDispatcher) { persist(state) }
        publish(state)
        state
      }

  suspend fun verifyRequired(): Map<EnvironmentCapability, EnvironmentCapabilityState> = coroutineScope {
    val java = async { verify(EnvironmentCapability.JAVA) }
    val sdk = async { verify(EnvironmentCapability.ANDROID_SDK) }
    mapOf(
        EnvironmentCapability.JAVA to java.await(),
        EnvironmentCapability.ANDROID_SDK to sdk.await(),
    )
  }

  suspend fun invalidate(capability: EnvironmentCapability) {
    mutexFor(capability).withLock {
      val state = EnvironmentCapabilityState(capability, CapabilityStatus.UNKNOWN)
      withContext(ioDispatcher) { persist(state) }
      publish(state)
    }
  }

  suspend fun markPreparing(capability: EnvironmentCapability, detail: String? = null) {
    mutexFor(capability).withLock {
      val state =
          (mutableStates.value[capability] ?: EnvironmentCapabilityState(capability)).copy(
              status = CapabilityStatus.PREPARING,
              detail = detail,
          )
      withContext(ioDispatcher) { persist(state) }
      publish(state)
    }
  }

  suspend fun markFailed(capability: EnvironmentCapability, detail: String?) {
    mutexFor(capability).withLock {
      val state = EnvironmentCapabilityState(
          capability = capability,
          status = CapabilityStatus.FAILED,
          checkedAtEpochMillis = System.currentTimeMillis(),
          detail = detail,
      )
      withContext(ioDispatcher) { persist(state) }
      publish(state)
    }
  }

  /** Creates optional feature directories without coupling them to base preparation. */
  suspend fun prepareSecondaryDirectories(): Result<Unit> = withContext(ioDispatcher) {
    runCatching {
      listOf(
          paths.androidIdeUi,
          paths.realmDbDir,
          paths.composeHome,
          paths.initScript.parentFile,
          paths.kotlincHome,
          paths.pluginHome,
          paths.kotlinLspHome,
          paths.serverConfigDir,
          paths.ktfmtHome,
          paths.gradleUserHome,
          paths.mavenRepository,
          paths.androidIdeProperties.parentFile,
      ).forEach { directory ->
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
          error("Unable to create directory: $directory")
        }
      }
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
      EnvironmentCapability.CMAKE -> {
        val versions = if (paths.cmakeHome.isDirectory) {
          paths.cmakeHome.listFiles()?.filter { it.isDirectory }.orEmpty()
        } else emptyList()
        versions.map { File(it, "bin/cmake") }
      }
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
