/*
 * Fast, tiered startup verification for the two required execution environments.
 * Copyright (C) 2027 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.startup.integrity

import android.content.Context
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.utils.Environment
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * NDK, CMake and Android SDK package inventory are deliberately excluded.
 * Filesystem work and process execution are always performed off the main thread.
 */
class StartupEnvironmentVerifier(context: Context) {

    private val appContext = context.applicationContext
    private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    suspend fun verify(): StartupEnvironmentResult = verificationMutex.withLock {
        try {
        withContext(Dispatchers.IO) {
            val registryFile = File(
                appContext.filesDir,
                "LinuxSystem/rootfs-registry/installed-rootfs.json",
            )
            if (!registryFile.isFile) {
                return@withContext StartupEnvironmentResult(
                    rootfsReady = false,
                    jdkReady = false,
                    failureReason = "No installed Linux Rootfs registry was found.",
                )
            }

            val installedRootfs = try {
                RootfsRegistry(appContext).listInstalled()
                    .sortedByDescending(InstalledRootfs::installedAtEpochMillis)
            } catch (cancelled: CancellationException) {
                throw cancelled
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
            val rootfs = withTimeoutOrNull(ROOTFS_CHECK_TOTAL_TIMEOUT_MILLIS) {
                findRunnableRootfs(rootfsCandidates.take(MAX_ROOTFS_PROBE_CANDIDATES))
            } ?: return@withContext StartupEnvironmentResult(
                    rootfsReady = false,
                    jdkReady = false,
                    failureReason = "The installed Linux Rootfs could not execute /bin/sh and /bin/echo.",
                )

            val javaExecutable = findJdkExecutable()
                ?: return@withContext StartupEnvironmentResult(
                    rootfsReady = true,
                    jdkReady = false,
                    rootfsId = rootfs.rootfsId,
                    failureReason = "A JDK executable was not found in the ZeroStudio toolchain directory.",
                )

            if (!isJdkVerificationCached(javaExecutable) && !verifyJdk(javaExecutable)) {
                invalidateJdkCache()
                return@withContext StartupEnvironmentResult(
                    rootfsReady = true,
                    jdkReady = false,
                    rootfsId = rootfs.rootfsId,
                    javaExecutable = javaExecutable.absolutePath,
                    failureReason = "The JDK executable exists but failed to run java -version.",
                )
            }

            cacheJdkVerification(javaExecutable)
            StartupEnvironmentResult(
                rootfsReady = true,
                jdkReady = true,
                rootfsId = rootfs.rootfsId,
                javaExecutable = javaExecutable.absolutePath,
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        StartupEnvironmentResult(
            rootfsReady = false,
            jdkReady = false,
            failureReason = "Startup environment verification failed: ${failure.message ?: failure.javaClass.simpleName}",
        )
    }
    }

    private suspend fun findRunnableRootfs(candidates: List<InstalledRootfs>): InstalledRootfs? {
        for (candidate in candidates) {
            if (isRootfsVerificationCached(candidate)) return candidate
            if (verifyGuestCommand(candidate)) {
                cacheRootfsVerification(candidate)
                return candidate
            }
        }
        return null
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
        var commandHandle: RuntimeCommandHandle? = null
        try {
            val result = withTimeoutOrNull(GUEST_CHECK_TOTAL_TIMEOUT_MILLIS) {
                client.connect()
                val handle = client.commands.execute(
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
                commandHandle = handle
                handle.result.first()
            } ?: return false

            completed = true
            return result.phase == RuntimeExecutionPhase.SUCCEEDED && result.exitStatus == 0
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        val sdkmanJavaRoot = File(Environment.SDKMAN_DIR, "candidates/java")
        val selectedVersion = File(Environment.SDKMAN_DIR, "java-selected.txt")
            .takeIf(File::isFile)
            ?.let { runCatching { it.readText().trim() }.getOrNull() }
            ?.takeIf(String::isNotBlank)
        val roots = listOf(
            File(Environment.PREFIX, "lib/jvm"),
            File(Environment.PREFIX, "opt"),
            sdkmanJavaRoot,
        )
        val candidates = buildList {
            selectedVersion?.let { version ->
                add(File(sdkmanJavaRoot, "$version/bin/java"))
            }
            add(File(sdkmanJavaRoot, "current/bin/java"))
            add(Environment.JAVA)
            roots.forEach { root ->
                if (root.isDirectory) {
                    root.listFiles()
                        ?.filter(File::isDirectory)
                        ?.forEach { directory -> add(File(directory, "bin/java")) }
                }
            }
        }
        return candidates.firstOrNull { java ->
            val javac = File(java.parentFile, "javac")
            java.isFile && java.canExecute() && java.length() > 0L &&
                javac.isFile && javac.canExecute() && javac.length() > 0L
        }
    }

    private fun verifyJdk(javaExecutable: File): Boolean {
        val javacExecutable = File(javaExecutable.parentFile, "javac")
        return runJdkTool(javaExecutable, "-version") &&
            runJdkTool(javacExecutable, "-version")
    }

    private fun runJdkTool(executable: File, argument: String): Boolean {
        return try {
            val processEnvironment = LinkedHashMap<String, String>()
            Environment.putEnvironment(processEnvironment, false)
            val javaHome = executable.parentFile.parentFile
            processEnvironment["JAVA_HOME"] = javaHome.absolutePath
            processEnvironment["HOME"] = appContext.filesDir.absolutePath
            processEnvironment["TMPDIR"] = appContext.cacheDir.absolutePath
            processEnvironment["PATH"] = executable.parentFile.absolutePath +
                File.pathSeparator + processEnvironment["PATH"].orEmpty()
            processEnvironment["LD_LIBRARY_PATH"] = File(javaHome, "lib").absolutePath +
                File.pathSeparator + processEnvironment["LD_LIBRARY_PATH"].orEmpty()

            val process = ProcessBuilder(executable.absolutePath, argument)
                .directory(appContext.filesDir)
                .redirectErrorStream(true)
                .apply { environment().putAll(processEnvironment) }
                .start()

            val exited = process.waitFor(JDK_COMMAND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            if (!exited) {
                process.destroyForcibly()
                process.waitFor(500L, TimeUnit.MILLISECONDS)
                return false
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.exitValue() == 0 && output.isNotBlank()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun isRootfsVerificationCached(rootfs: InstalledRootfs): Boolean {
        val fingerprint = buildRootfsFingerprint(rootfs)
        val checkedAt = preferences.getLong(KEY_ROOTFS_CHECKED_AT, 0L)
        return preferences.getString(KEY_ROOTFS_FINGERPRINT, null) == fingerprint &&
            preferences.getString(KEY_ROOTFS_ID, null) == rootfs.rootfsId &&
            isFresh(checkedAt)
    }

    private fun cacheRootfsVerification(rootfs: InstalledRootfs) {
        preferences.edit()
            .putString(KEY_ROOTFS_ID, rootfs.rootfsId)
            .putString(KEY_ROOTFS_FINGERPRINT, buildRootfsFingerprint(rootfs))
            .putLong(KEY_ROOTFS_CHECKED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun isJdkVerificationCached(javaExecutable: File): Boolean {
        val checkedAt = preferences.getLong(KEY_JDK_CHECKED_AT, 0L)
        return preferences.getString(KEY_JDK_FINGERPRINT, null) == buildJdkFingerprint(javaExecutable) &&
            isFresh(checkedAt)
    }

    private fun cacheJdkVerification(javaExecutable: File) {
        preferences.edit()
            .putString(KEY_JDK_FINGERPRINT, buildJdkFingerprint(javaExecutable))
            .putLong(KEY_JDK_CHECKED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun buildRootfsFingerprint(rootfs: InstalledRootfs): String {
        val root = File(rootfs.absolutePath)
        val paths = listOf(
            File(root, "bin/sh"),
            File(root, "usr/bin/sh"),
            File(root, "bin/echo"),
            File(root, "usr/bin/echo"),
            File(root, "etc/os-release"),
            File(root, "etc/issue"),
        )
        val fileState = paths.joinToString("|") { file ->
            "${file.absolutePath}:${file.exists()}:${file.length()}:${file.lastModified()}"
        }
        return "${rootfs.rootfsId}|${rootfs.backendId}|${rootfs.absolutePath}|$fileState"
    }

    private fun buildJdkFingerprint(javaExecutable: File): String {
        val javac = File(javaExecutable.parentFile, "javac")
        return "${javaExecutable.absolutePath}:${javaExecutable.length()}:${javaExecutable.lastModified()}|" +
            "${javac.absolutePath}:${javac.length()}:${javac.lastModified()}"
    }

    private fun isFresh(checkedAt: Long): Boolean =
        checkedAt > 0L && System.currentTimeMillis() - checkedAt in 0..CACHE_TTL_MILLIS

    private fun invalidateJdkCache() {
        preferences.edit()
            .remove(KEY_JDK_FINGERPRINT)
            .remove(KEY_JDK_CHECKED_AT)
            .apply()
    }

    private companion object {
        val verificationMutex = Mutex()
        const val PREFERENCES_NAME = "startup_environment_integrity"
        const val KEY_ROOTFS_ID = "verified_rootfs_id"
        const val KEY_ROOTFS_FINGERPRINT = "verified_rootfs_fingerprint"
        const val KEY_ROOTFS_CHECKED_AT = "verified_rootfs_at"
        const val KEY_JDK_FINGERPRINT = "verified_jdk_fingerprint"
        const val KEY_JDK_CHECKED_AT = "verified_jdk_at"
        const val CACHE_TTL_MILLIS = 12L * 60L * 60L * 1_000L
        const val GUEST_COMMAND_TIMEOUT_MILLIS = 5_000L
        const val GUEST_CHECK_TOTAL_TIMEOUT_MILLIS = 10_000L
        const val ROOTFS_CHECK_TOTAL_TIMEOUT_MILLIS = 12_000L
        const val MAX_ROOTFS_PROBE_CANDIDATES = 2
        const val COMMAND_CANCEL_TIMEOUT_MILLIS = 1_000L
        const val JDK_COMMAND_TIMEOUT_MILLIS = 5_000L
    }
}
