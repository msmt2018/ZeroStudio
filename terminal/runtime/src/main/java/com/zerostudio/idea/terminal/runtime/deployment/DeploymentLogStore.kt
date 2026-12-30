package com.zerostudio.idea.terminal.runtime.deployment

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.charset.StandardCharsets

/**
 * Crash-safe, bounded deployment event history shared by the service and UI processes.
 *
 * Each update is committed through AtomicFile while an OS file lock serializes
 * readers and writers across processes. The store retains only the newest
 * [MAX_EVENTS] records and returns records for one task id at a time.
 */
class DeploymentLogStore(context: Context) {
    private val directory = File(
        context.applicationContext.filesDir,
        "LinuxSystem/deployment",
    )
    private val atomicFile = AtomicFile(File(directory, "deployment-logs.json"))
    private val lockFile = File(directory, "deployment-logs.lock")

    init {
        check(directory.exists() || directory.mkdirs()) {
            "Unable to create deployment log directory: $directory"
        }
    }

    fun append(event: DeploymentLogEvent) = withLock {
        val events = readUnlocked().toMutableList()
        events += event.copy(message = event.message.take(MAX_MESSAGE_LENGTH))
        val retained = events.takeLast(MAX_EVENTS)
        writeUnlocked(retained)
    }

    fun read(taskId: String): List<DeploymentLogEvent> = withLock {
        readUnlocked().filter { it.taskId == taskId }.takeLast(MAX_EVENTS)
    }

    fun readLines(taskId: String): List<String> = read(taskId).map { event ->
        "[${event.phase.name}] [${event.level.name}] ${event.message}"
    }

    private fun readUnlocked(): List<DeploymentLogEvent> {
        val json = try {
            atomicFile.openRead().use { input ->
                JSONObject(input.readBytes().toString(StandardCharsets.UTF_8))
            }
        } catch (_: FileNotFoundException) {
            return emptyList()
        } catch (_: Exception) {
            atomicFile.delete()
            return emptyList()
        }

        val array = json.optJSONArray("events") ?: return emptyList()
        return buildList(minOf(array.length(), MAX_EVENTS)) {
            val start = (array.length() - MAX_EVENTS).coerceAtLeast(0)
            for (index in start until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val taskId = item.optString("taskId").takeIf(String::isNotBlank) ?: continue
                val phase = runCatching {
                    DeploymentPhase.valueOf(item.optString("phase"))
                }.getOrNull() ?: continue
                val level = runCatching {
                    DeploymentLogLevel.valueOf(item.optString("level"))
                }.getOrNull() ?: continue
                add(
                    DeploymentLogEvent(
                        taskId = taskId,
                        sequence = item.optLong("sequence"),
                        timestampEpochMillis = item.optLong("timestampEpochMillis"),
                        phase = phase,
                        level = level,
                        message = item.optString("message").take(MAX_MESSAGE_LENGTH),
                    ),
                )
            }
        }
    }

    private fun writeUnlocked(events: List<DeploymentLogEvent>) {
        val array = JSONArray()
        events.takeLast(MAX_EVENTS).forEach { event ->
            array.put(
                JSONObject()
                    .put("taskId", event.taskId)
                    .put("sequence", event.sequence)
                    .put("timestampEpochMillis", event.timestampEpochMillis)
                    .put("phase", event.phase.name)
                    .put("level", event.level.name)
                    .put("message", event.message.take(MAX_MESSAGE_LENGTH)),
            )
        }
        val root = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("events", array)
        val output = atomicFile.startWrite()
        try {
            output.write(root.toString().toByteArray(StandardCharsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (error: Throwable) {
            atomicFile.failWrite(output)
            throw error
        }
    }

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
        const val MAX_EVENTS = 200
        const val MAX_MESSAGE_LENGTH = 16 * 1024
        val processLock = Any()
    }
}
