package com.zerostudio.idea.terminal.runtime.backend.chroot

import java.io.File
import java.util.concurrent.TimeUnit

enum class RootAccessStatus {
    GRANTED,
    CONSENT_REQUIRED,
    SU_NOT_FOUND,
    DENIED,
    TIMED_OUT,
    EXECUTION_FAILED,
}

data class RootAccessResult(
    val status: RootAccessStatus,
    val suExecutable: File? = null,
    val effectiveUid: Int? = null,
    val diagnostic: String = "",
) {
    val isGranted: Boolean
        get() = status == RootAccessStatus.GRANTED && effectiveUid == 0 && suExecutable != null
}

/**
 * Uses the common su -c protocol exposed by Magisk, KernelSU, APatch and other
 * compatible root managers. Call this only after the user confirms the
 * Chroot-specific root permission explanation in the UI.
 *
 * The probe command is a constant and contains no caller-controlled input.
 */
fun interface RootAccessRequester {
    fun requestRootAccess(userConfirmed: Boolean, timeoutMillis: Long): RootAccessResult
}

fun RootAccessRequester.requestRootAccess(userConfirmed: Boolean): RootAccessResult =
    requestRootAccess(userConfirmed, 60_000L)

class RootAccessCoordinator(
    private val suCandidates: List<File> = DEFAULT_SU_CANDIDATES.map(::File),
) : RootAccessRequester {
    override fun requestRootAccess(
        userConfirmed: Boolean,
        timeoutMillis: Long,
    ): RootAccessResult {
        if (!userConfirmed) {
            return RootAccessResult(
                status = RootAccessStatus.CONSENT_REQUIRED,
                diagnostic = "User consent is required before requesting root access",
            )
        }
        require(timeoutMillis in 1_000L..60_000L) { "Root authorization timeout must be between 1 and 60 seconds" }

        val candidates = suCandidates.mapNotNull { candidate ->
            runCatching { candidate.canonicalFile }.getOrNull()
        }.distinctBy(File::getPath).filter { it.isFile && it.canExecute() }

        if (candidates.isEmpty()) {
            return RootAccessResult(
                status = RootAccessStatus.SU_NOT_FOUND,
                diagnostic = "No executable standard-su entry point was found",
            )
        }

        var lastDiagnostic = "Root authorization was not granted"
        for (su in candidates) {
            val result = probe(su, timeoutMillis)
            if (result.isGranted) return result
            if (result.status == RootAccessStatus.TIMED_OUT || result.status == RootAccessStatus.DENIED) return result
            lastDiagnostic = result.diagnostic
        }
        return RootAccessResult(
            status = RootAccessStatus.DENIED,
            diagnostic = lastDiagnostic,
        )
    }

    private fun probe(su: File, timeoutMillis: Long): RootAccessResult {
        val process = try {
            val builder = ProcessBuilder(su.absolutePath, "-c", "id -u")
                .redirectErrorStream(true)
            builder.environment()["PATH"] = HOST_PATH
            builder.start()
        } catch (error: Throwable) {
            return RootAccessResult(
                status = RootAccessStatus.EXECUTION_FAILED,
                suExecutable = su,
                diagnostic = "Unable to start su: ${error.message ?: error.javaClass.simpleName}",
            )
        }

        return try {
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                process.destroy()
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly()
                RootAccessResult(
                    status = RootAccessStatus.TIMED_OUT,
                    suExecutable = su,
                    diagnostic = "Root manager authorization timed out",
                )
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_DIAGNOSTIC_CHARS) }.trim()
                if (process.exitValue() != 0) {
                    RootAccessResult(
                        status = RootAccessStatus.DENIED,
                        suExecutable = su,
                        diagnostic = output.ifBlank { "Root manager denied the request" },
                    )
                } else {
                    val uid = output.lineSequence().lastOrNull()?.trim()?.toIntOrNull()
                    if (uid == 0) {
                        RootAccessResult(
                            status = RootAccessStatus.GRANTED,
                            suExecutable = su,
                            effectiveUid = uid,
                            diagnostic = "Root authorization confirmed (uid=0)",
                        )
                    } else {
                        RootAccessResult(
                            status = RootAccessStatus.DENIED,
                            suExecutable = su,
                            effectiveUid = uid,
                            diagnostic = "su did not return effective uid 0",
                        )
                    }
                }
            }
        } catch (error: Throwable) {
            if (error is InterruptedException) Thread.currentThread().interrupt()
            process.destroyForcibly()
            RootAccessResult(
                status = RootAccessStatus.EXECUTION_FAILED,
                suExecutable = su,
                diagnostic = "Root authorization probe failed: ${error.message ?: error.javaClass.simpleName}",
            )
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private companion object {
        const val HOST_PATH = "/system/bin:/system/xbin:/vendor/bin"
        const val MAX_DIAGNOSTIC_CHARS = 512
        val DEFAULT_SU_CANDIDATES = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/debug_ramdisk/su",
            "/sbin/.magisk/busybox/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
            "/data/adb/magisk/busybox/su",
        )
    }
}
