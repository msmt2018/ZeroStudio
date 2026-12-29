package com.zerostudio.idea.terminal.runtime.deployment

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.charset.StandardCharsets

/**
 * Durable snapshot store shared by the deployment service process and the UI.
 *
 * Every read-modify-write operation is guarded by an OS file lock. AtomicFile
 * protects the last committed snapshot against process death during a write.
 */
class DeploymentTaskStore(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "LinuxSystem/deployment")
    private val atomicFile = AtomicFile(File(directory, "deployment-state.json"))
    private val requestAtomicFile = AtomicFile(File(directory, "deployment-request.json"))
    private val lockFile = File(directory, "deployment-state.lock")

    init {
        check(directory.exists() || directory.mkdirs()) {
            "Unable to create deployment state directory: $directory"
        }
    }

    fun read(): DeploymentSnapshot = withLock { readUnlocked() }

    fun write(snapshot: DeploymentSnapshot) = withLock {
        val current = readUnlocked()
        require(snapshot.revision >= current.revision) {
            "Deployment revision cannot move backwards: ${current.revision} -> ${snapshot.revision}"
        }
        val json = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("taskId", snapshot.taskId)
            .put("revision", snapshot.revision)
            .put("phase", snapshot.phase.name)
            .put("message", snapshot.message)
            .put("errorCode", snapshot.errorCode)
            .put("errorMessage", snapshot.errorMessage)
            .put("startedAtEpochMillis", snapshot.startedAtEpochMillis)
            .put("updatedAtEpochMillis", snapshot.updatedAtEpochMillis)
        snapshot.progress?.let { progress ->
            json.put(
                "progress",
                JSONObject()
                    .put("completedBytes", progress.completedBytes)
                    .put("totalBytes", progress.totalBytes)
                    .put("completedSteps", progress.completedSteps)
                    .put("totalSteps", progress.totalSteps),
            )
        }
        val output = atomicFile.startWrite()
        try {
            output.write(json.toString().toByteArray(StandardCharsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (error: Throwable) {
            atomicFile.failWrite(output)
            throw error
        }
    }


    /**
     * Persists the immutable input needed to replay an interrupted deployment.
     * DeploymentRequest must not contain credentials or short-lived secrets.
     */
    fun writeRequest(request: DeploymentRequest) = withLock {
        val json = JSONObject()
            .put("schemaVersion", REQUEST_SCHEMA_VERSION)
            .put("taskId", request.taskId)
            .put("rootfsId", request.rootfsId)
            .put("distribution", request.distribution)
            .put("release", request.release)
            .put("architecture", request.architecture)
            .put("archiveUrl", request.archiveUrl)
            .put("expectedSha256", request.expectedSha256)
            .put("checksumUrl", request.checksumUrl)
            .put("installationDirectory", request.installationDirectory.absolutePath)
            .put("backendId", request.backendId)
            .put("rootAccessConfirmed", request.rootAccessConfirmed)
        val output = requestAtomicFile.startWrite()
        try {
            output.write(json.toString().toByteArray(StandardCharsets.UTF_8))
            requestAtomicFile.finishWrite(output)
        } catch (error: Throwable) {
            requestAtomicFile.failWrite(output)
            throw error
        }
    }

    fun readRequest(): DeploymentRequest? = withLock {
        val json = try {
            requestAtomicFile.openRead().use { input ->
                JSONObject(input.readBytes().toString(StandardCharsets.UTF_8))
            }
        } catch (_: FileNotFoundException) {
            return@withLock null
        }
        require(json.optInt("schemaVersion", -1) == REQUEST_SCHEMA_VERSION) {
            "Unsupported persisted deployment request schema"
        }
        DeploymentRequest(
            taskId = json.getString("taskId"),
            rootfsId = json.getString("rootfsId"),
            distribution = json.getString("distribution"),
            release = json.getString("release"),
            architecture = json.getString("architecture"),
            archiveUrl = json.getString("archiveUrl"),
            expectedSha256 = json.optString("expectedSha256").takeUnless { it.isBlank() || it == "null" },
            checksumUrl = json.optString("checksumUrl").takeUnless { it.isBlank() || it == "null" },
            installationDirectory = File(json.getString("installationDirectory")),
            backendId = json.getString("backendId"),
            rootAccessConfirmed = json.optBoolean("rootAccessConfirmed", false),
        )
    }

    fun clearRequest() = withLock {
        requestAtomicFile.delete()
    }

    private fun readUnlocked(): DeploymentSnapshot {
        val json = try {
            atomicFile.openRead().use { input ->
                JSONObject(input.readBytes().toString(StandardCharsets.UTF_8))
            }
        } catch (_: FileNotFoundException) {
            return DeploymentSnapshot()
        }
        val progressJson = json.optJSONObject("progress")
        val progress = progressJson?.let {
            DeploymentProgress(
                completedBytes = it.nullableLong("completedBytes"),
                totalBytes = it.nullableLong("totalBytes"),
                completedSteps = it.nullableInt("completedSteps"),
                totalSteps = it.nullableInt("totalSteps"),
            )
        }
        return DeploymentSnapshot(
            taskId = json.optString("taskId").takeUnless { it == "null" || it.isBlank() },
            revision = json.optLong("revision", 0L),
            phase = runCatching {
                DeploymentPhase.valueOf(json.optString("phase", DeploymentPhase.IDLE.name))
            }.getOrDefault(DeploymentPhase.FAILED),
            progress = progress,
            message = json.optString("message"),
            errorCode = json.optString("errorCode").takeUnless { it == "null" || it.isBlank() },
            errorMessage = json.optString("errorMessage").takeUnless { it == "null" || it.isBlank() },
            startedAtEpochMillis = json.nullableLong("startedAtEpochMillis"),
            updatedAtEpochMillis = json.optLong("updatedAtEpochMillis", System.currentTimeMillis()),
        )
    }

    private fun JSONObject.nullableLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)

    private fun JSONObject.nullableInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun <T> withLock(block: () -> T): T = synchronized(processLock) {
        FileOutputStream(lockFile, true).use { stream ->
            val channel: FileChannel = stream.channel
            val lock: FileLock = channel.lock()
            try {
                block()
            } finally {
                lock.release()
            }
        }
    }

    private companion object {
        const val SCHEMA_VERSION = 1
        const val REQUEST_SCHEMA_VERSION = 1
        val processLock = Any()
    }
}
