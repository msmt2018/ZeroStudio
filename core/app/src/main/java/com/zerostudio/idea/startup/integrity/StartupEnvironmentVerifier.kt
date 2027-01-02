/*
 * Fast, tiered startup verification for the two required execution environments.
 * Copyright (C) 2027 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.integrity

import android.content.Context
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.utils.Environment
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class StartupEnvironmentResult(
    val rootfsReady: Boolean,
    val jdkReady: Boolean,
    val rootfsId: String? = null,
    val javaExecutable: String? = null,
    val failureReason: String? = null,
) {
    val isReady: Boolean
        get() = rootfsReady && jdkReady
}

/**
 * Verifies only the two environments required to enter IDE Home:
 * 1. An installed Linux Rootfs that can execute a real guest command.
 * 2. A host-side JDK that can execute on Android.
 *
 * NDK, CMake, Android SDK package inventory and optional tools are deliberately excluded.
 * Filesystem work and process execution are always performed off the main thread.
 */
class StartupEnvironmentVerifier(context: Context) {

    private val appContext = context.applicationContext
    private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    suspend fun verify(): StartupEnvironmentResult = withContext(Dispatchers.IO) {
        val installedRootfs = try {
            RootfsRegistry(appContext).listInstalled()
                .sortedByDescending(InstalledRootfs::installedAtEpochMillis)
        } catch (failure: Exception) {
            return@withContext StartupEnvironmentResult(
                rootfsReady = false,
                jdkReady = false,
                failureReason = "Unable to read the installed Linux Rootfs registry: ${failure.message}",
            )
        }

        val rootfsCandidates = installedRootfs.filter(::hasRequiredRootfsLayout)
        if (rootfsCandidates.isEmpty()) {
            return@withContext StartupEnvironmentResult(
                rootfsReady = false,
                jdkReady = false,
                failureReason = "No complete, executable Linux Rootfs installation was found.",
            )
        }

        Environment.init(appContext)
        val javaExecutable = findJdkExecutable()
            ?: return@withContext StartupEnvironmentResult(
                rootfsReady = false,
                jdkReady = false,
                failureReason = "A runnable JDK was not found in the ZeroStudio toolchain directory.",
            )

        val rootfs = rootfsCandidates.first()
        val fingerprint = buildFingerprint(rootfs, javaExecutable)
        val checkedAt = preferences.getLong(KEY_CHECKED_AT, 0L)
        val cachedFingerprint = preferences.getString(KEY_FINGERPRINT, null)
        if (
            cachedFingerprint == fingerprint &&
            checkedAt > 0L &&
            System.currentTimeMillis() - checkedAt in 0..CACHE_TTL_MILLIS
        ) {
            return@withContext StartupEnvironmentResult(
                rootfsReady = true,
                jdkReady = true,
                rootfsId = rootfs.rootfsId,
                javaExecutable = javaExecutable.absolutePath,
            )
        }

        val executableRootfs = rootfsCandidates.firstOrNull { candidate ->
            verifyGuestCommand(candidate)
        }
        if (executableRootfs == null) {
            invalidateCache()
            return@withContext StartupEnvironmentResult(
                rootfsReady = false,
                jdkReady = false,
                failureReason = "The installed Linux Rootfs could not execute /bin/sh and /bin/echo.",
            )
        }

        if (!verifyJdk(javaExecutable)) {
            invalidateCache()
            return@withContext StartupEnvironmentResult(
                rootfsReady = true,
                jdkReady = false,
                rootfsId = executableRootfs.rootfsId,
                javaExecutable = javaExecutable.absolutePath,
                failureReason = "The JDK executable exists but failed to run java -version.",
            )
        }

        preferences.edit()
            .putString(KEY_FINGERPRINT, buildFingerprint(executableRootfs, javaExecutable))
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .apply()

        StartupEnvironmentResult(
            rootfsReady = true,
            jdkReady = true,
            rootfsId = executableRootfs.rootfsId,
            javaExecutable = javaExecutable.absolutePath,
        )
    }

    private fun hasRequiredRootfsLayout(rootfs: InstalledRootfs): Boolean {
        val directory = runCatching { File(rootfs.absolutePath).canonicalFile }.getOrNull()
            ?: return false
        val managedRoot = File(appContext.filesDir, "LinuxSystem").canonicalFile
        if (!directory.isDirectory || !directory.path.startsWith(managedRoot.path + File.separator)) {
            return false
        }
        val shell = listOf(File(directory, "bin/sh"), File(directory, "usr/bin/sh"))
            .firstOrNull { it.isFile && it.canExecute() }
            ?: return false
        val echo = listOf(File(directory, "bin/echo"), File(directory, "usr/bin/echo"))
            .firstOrNull { it.isFile && it.canExecute() }
            ?: return false
        val osRelease = File(directory, "etc/os-release")
        val issue = File(directory, "etc/issue")
        return shell.length() > 0L && echo.length() > 0L && (osRelease.isFile || issue.isFile)
    }

    private suspend fun verifyGuestCommand(rootfs: InstalledRootfs): Boolean {
        val client = TerminalRuntimeClient(appContext)
        var completed = false
        var commandHandle: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle? = null
        try {
            client.connect()
            commandHandle = client.commands.execute(
                RuntimeCommandRequest(
                    rootfsId = RootfsId(rootfs.rootfsId),
                    executable = "/bin/sh",
                    arguments = listOf("-c", "/bin/echo ZERO_STUDIO_ROOTFS_READY"),
                    workingDirectory = "/",
                    backendId = rootfs.backendId,
                    timeoutMillis = GUEST_COMMAND_TIMEOUT_MILLIS,
                    outputQuotaBytes = 4_096L,
                    resourcePolicy = RuntimeResourcePolicy(
                        maxConcurrentProcesses = 1,
                        maxOutputBytes = 4_096L,
                        maxExecutionDurationMillis = GUEST_COMMAND_TIMEOUT_MILLIS,
                    ),
                    labels = mapOf("purpose" to "startup-integrity-check"),
                ),
            )
            val result = withTimeoutOrNull(GUEST_COMMAND_TIMEOUT_MILLIS + COMMAND_RESULT_GRACE_MILLIS) {
                commandHandle.result.first()
            } ?: return false
            completed = true
            return result.phase == RuntimeExecutionPhase.SUCCEEDED && result.exitStatus == 0
        } catch (_: Exception) {
            return false
        } finally {
            if (!completed) {
                commandHandle?.let { handle ->
                    runCatching {
                        withTimeoutOrNull(COMMAND_CANCEL_TIMEOUT_MILLIS) { handle.cancel() }
                    }
                }
            }
            client.close()
        }
    }

    private fun findJdkExecutable(): File? {
        val roots = listOf(
            File(Environment.PREFIX, "lib/jvm"),
            File(Environment.PREFIX, "opt"),
        )
        val candidates = buildList {
            add(Environment.JAVA)
            roots.forEach { root ->
                if (root.isDirectory) {
                    root.listFiles()
                        ?.asSequence()
                        ?.filter(File::isDirectory)
                        ?.map { File(it, "bin/java") }
                        ?.let(::addAll)
                }
            }
        }
        return candidates.firstOrNull { it.isFile && it.canExecute() && it.length() > 0L }
    }

    private fun verifyJdk(javaExecutable: File): Boolean {
        return try {
            val environment = LinkedHashMap<String, String>()
            Environment.putEnvironment(environment, false)
            environment["JAVA_HOME"] = javaExecutable.parentFile.parentFile.absolutePath
            environment["PATH"] = javaExecutable.parentFile.absolutePath +
                File.pathSeparator + environment["PATH"].orEmpty()

            val process = ProcessBuilder(javaExecutable.absolutePath, "-version")
                .directory(Environment.HOME)
                .redirectErrorStream(true)
                .apply { environment().putAll(environment) }
                .start()

            val exited = process.waitFor(JDK_COMMAND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            if (!exited) {
                process.destroyForcibly()
                process.waitFor(500L, TimeUnit.MILLISECONDS)
                return false
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.exitValue() == 0 && output.contains("version", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    private fun buildFingerprint(rootfs: InstalledRootfs, javaExecutable: File): String {
        val root = File(rootfs.absolutePath)
        val paths = listOf(
            File(root, "bin/sh"),
            File(root, "usr/bin/sh"),
            File(root, "bin/echo"),
            File(root, "usr/bin/echo"),
            File(root, "etc/os-release"),
            File(root, "etc/issue"),
            javaExecutable,
        )
        val fileState = paths.joinToString("|") { file ->
            "${file.absolutePath}:${file.exists()}:${file.length()}:${file.lastModified()}"
        }
        return "${rootfs.rootfsId}|${rootfs.backendId}|${rootfs.absolutePath}|$fileState"
    }

    private fun invalidateCache() {
        preferences.edit()
            .remove(KEY_FINGERPRINT)
            .remove(KEY_CHECKED_AT)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "startup_environment_integrity"
        const val KEY_FINGERPRINT = "verified_fingerprint"
        const val KEY_CHECKED_AT = "verified_at"
        const val CACHE_TTL_MILLIS = 12L * 60L * 60L * 1_000L
        const val GUEST_COMMAND_TIMEOUT_MILLIS = 5_000L
        const val COMMAND_RESULT_GRACE_MILLIS = 2_000L
        const val COMMAND_CANCEL_TIMEOUT_MILLIS = 1_000L
        const val JDK_COMMAND_TIMEOUT_MILLIS = 5_000L
    }
}
