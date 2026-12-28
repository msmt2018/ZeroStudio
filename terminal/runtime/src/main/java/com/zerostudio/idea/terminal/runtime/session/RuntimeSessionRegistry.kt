package com.zerostudio.idea.terminal.runtime.session

import android.content.Context
import android.util.AtomicFile
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.charset.StandardCharsets

/**
 * Durable metadata for sessions owned by the terminal runtime service.
 *
 * Process objects, PTY descriptors, output streams, Rootfs leases, authorization
 * tokens and environment values are deliberately never persisted. A persisted
 * PID is considered live only when its Linux /proc start-time still matches.
 */
data class RuntimeSessionRecord(
    val sessionId: String,
    val rootfsId: String,
    val purpose: RuntimeSessionPurpose,
    val lifecycle: RuntimeLifecyclePolicy,
    val phase: TerminalSessionPhase,
    val backendId: String?,
    val processId: Int?,
    val processGroupId: Int?,
    val processStartTimeTicks: Long?,
    val clientId: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val revision: Long,
    val exitStatus: Int? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
) {
    init {
        RuntimeSessionId(sessionId)
        require(rootfsId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")))
        require(clientId.isNotBlank() && clientId.length <= 128)
        require(processId == null || processId > 0)
        require(processGroupId == null || processGroupId > 0)
        require(processStartTimeTicks == null || processStartTimeTicks >= 0L)
        require(createdAtEpochMillis >= 0L)
        require(updatedAtEpochMillis >= createdAtEpochMillis)
        require(revision >= 0L)
        require(
            (processId == null && processGroupId == null && processStartTimeTicks == null) ||
                (processId != null && processGroupId != null && processStartTimeTicks != null),
        ) { "Process identity must be fully specified or fully absent" }
    }

    fun toSnapshot() = com.zerostudio.idea.terminal.runtime.api.RuntimeSessionSnapshot(
        sessionId = RuntimeSessionId(sessionId),
        rootfsId = com.zerostudio.idea.terminal.runtime.api.RootfsId(rootfsId),
        purpose = purpose,
        lifecycle = lifecycle,
        phase = phase,
        backendId = backendId,
        processId = processId,
        processGroupId = processGroupId,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        exitStatus = exitStatus,
        errorCode = errorCode,
        errorMessage = errorMessage,
        revision = revision,
    )
}

interface RuntimeSessionRecordStore {
    fun get(sessionId: RuntimeSessionId): RuntimeSessionRecord?
    fun list(): List<RuntimeSessionRecord>
    fun put(record: RuntimeSessionRecord)
    fun remove(sessionId: RuntimeSessionId): Boolean
}

/**
 * Process-safe registry backed by AtomicFile and an OS file lock.
 *
 * AtomicFile prevents partially-written JSON after a crash. FileChannel.lock
 * serializes updates across the isolated service and app processes.
 */
class RuntimeSessionRegistry(context: Context) : RuntimeSessionRecordStore {
    private val directory = File(context.applicationContext.filesDir, "LinuxSystem/runtime-sessions")
    private val atomicFile = AtomicFile(File(directory, "sessions-v1.json"))
    private val lockFile = File(directory, "sessions.lock")

    init {
        check(directory.isDirectory || directory.mkdirs()) {
            "Unable to create runtime session registry: $directory"
        }
    }

    override fun get(sessionId: RuntimeSessionId): RuntimeSessionRecord? =
        withLock { readAll()[sessionId.value] }

    override fun list(): List<RuntimeSessionRecord> =
        withLock { readAll().values.sortedBy { it.createdAtEpochMillis } }

    override fun put(record: RuntimeSessionRecord) = withLock {
        val records = readAll().toMutableMap()
        val previous = records[record.sessionId]
        require(previous == null || record.revision > previous.revision ||
            (record.revision == previous.revision && record == previous)) {
            "Session record revision must increase monotonically"
        }
        records[record.sessionId] = record
        writeAll(records)
    }

    override fun remove(sessionId: RuntimeSessionId): Boolean = withLock {
        val records = readAll().toMutableMap()
        val removed = records.remove(sessionId.value) != null
        if (removed) writeAll(records)
        removed
    }

    /**
     * Reconciles active records against the live process table.
     *
     * A missing process or a PID whose start-time differs is marked ORPHANED.
     * This method never attempts to attach to an unverified PID.
     */
    fun reconcileProcesses(
        processIdentity: (pid: Int) -> LinuxProcessIdentity?,
        nowEpochMillis: Long = System.currentTimeMillis(),
    ): List<RuntimeSessionRecord> = withLock {
        val records = readAll().toMutableMap()
        val changed = ArrayList<RuntimeSessionRecord>()
        records.values.filter { it.phase in TerminalSessionSnapshot.ACTIVE_PHASES }.forEach { record ->
            val pid = record.processId
            val expectedStart = record.processStartTimeTicks
            val actual = if (pid != null) processIdentity(pid) else null
            val valid = pid != null &&
                expectedStart != null &&
                actual != null &&
                actual.processId == pid &&
                actual.startTimeTicks == expectedStart &&
                actual.processGroupId == record.processGroupId
            if (!valid) {
                val orphaned = record.copy(
                    phase = TerminalSessionPhase.ORPHANED,
                    updatedAtEpochMillis = maxOf(nowEpochMillis, record.updatedAtEpochMillis),
                    revision = record.revision + 1L,
                    errorCode = "SESSION_PROCESS_IDENTITY_MISMATCH",
                    errorMessage = "The owning process is no longer verifiably alive; the PTY cannot be resumed.",
                )
                records[record.sessionId] = orphaned
                changed += orphaned
            }
        }
        if (changed.isNotEmpty()) writeAll(records)
        changed
    }

    private fun readAll(): Map<String, RuntimeSessionRecord> {
        val raw = try {
            atomicFile.openRead().use { it.readBytes().toString(StandardCharsets.UTF_8) }
        } catch (_: FileNotFoundException) {
            return emptyMap()
        }
        val root = JSONObject(raw)
        require(root.optInt("schemaVersion") == SCHEMA_VERSION) {
            "Unsupported runtime session registry schema"
        }
        val array = root.optJSONArray("sessions") ?: JSONArray()
        return buildMap {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val record = item.toRecord()
                require(put(record.sessionId, record) == null) {
                    "Duplicate session id in runtime session registry"
                }
            }
        }
    }

    private fun writeAll(records: Map<String, RuntimeSessionRecord>) {
        val array = JSONArray()
        records.values.sortedBy { it.sessionId }.forEach { array.put(it.toJson()) }
        val output = atomicFile.startWrite()
        try {
            output.write(
                JSONObject()
                    .put("schemaVersion", SCHEMA_VERSION)
                    .put("sessions", array)
                    .toString()
                    .toByteArray(StandardCharsets.UTF_8),
            )
            output.fd.sync()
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

    private fun RuntimeSessionRecord.toJson(): JSONObject = JSONObject()
        .put("sessionId", sessionId)
        .put("rootfsId", rootfsId)
        .put("purpose", purpose.name)
        .put("lifecycle", lifecycle.toPersistedValue())
        .put("phase", phase.name)
        .put("backendId", backendId)
        .put("processId", processId)
        .put("processGroupId", processGroupId)
        .put("processStartTimeTicks", processStartTimeTicks)
        .put("clientId", clientId)
        .put("createdAtEpochMillis", createdAtEpochMillis)
        .put("updatedAtEpochMillis", updatedAtEpochMillis)
        .put("revision", revision)
        .put("exitStatus", exitStatus)
        .put("errorCode", errorCode)
        .put("errorMessage", errorMessage)

    private fun JSONObject.toRecord(): RuntimeSessionRecord = RuntimeSessionRecord(
        sessionId = getString("sessionId"),
        rootfsId = getString("rootfsId"),
        purpose = RuntimeSessionPurpose.valueOf(getString("purpose")),
        lifecycle = getString("lifecycle").toLifecyclePolicy(),
        phase = TerminalSessionPhase.valueOf(getString("phase")),
        backendId = nullableString("backendId"),
        processId = nullableInt("processId"),
        processGroupId = nullableInt("processGroupId"),
        processStartTimeTicks = nullableLong("processStartTimeTicks"),
        clientId = getString("clientId"),
        createdAtEpochMillis = getLong("createdAtEpochMillis"),
        updatedAtEpochMillis = getLong("updatedAtEpochMillis"),
        revision = getLong("revision"),
        exitStatus = nullableInt("exitStatus"),
        errorCode = nullableString("errorCode"),
        errorMessage = nullableString("errorMessage"),
    )

    private fun JSONObject.nullableString(key: String): String? =
        if (isNull(key)) null else getString(key)

    private fun JSONObject.nullableInt(key: String): Int? =
        if (isNull(key)) null else getInt(key)

    private fun JSONObject.nullableLong(key: String): Long? =
        if (isNull(key)) null else getLong(key)

    private fun RuntimeLifecyclePolicy.toPersistedValue(): String = when (this) {
        RuntimeLifecyclePolicy.Attached -> "attached"
        RuntimeLifecyclePolicy.ServiceOwned -> "service_owned"
        RuntimeLifecyclePolicy.Task -> "task"
        RuntimeLifecyclePolicy.Persistent -> "persistent"
    }

    private fun String.toLifecyclePolicy(): RuntimeLifecyclePolicy = when (this) {
        "attached" -> RuntimeLifecyclePolicy.Attached
        "service_owned" -> RuntimeLifecyclePolicy.ServiceOwned
        "task" -> RuntimeLifecyclePolicy.Task
        "persistent" -> RuntimeLifecyclePolicy.Persistent
        else -> error("Unsupported runtime lifecycle policy: $this")
    }

    private companion object {
        const val SCHEMA_VERSION = 1
        val processLock = Any()
    }
}

data class LinuxProcessIdentity(
    val processId: Int,
    val parentProcessId: Int,
    val processGroupId: Int,
    val startTimeTicks: Long,
)

/**
 * Reads Linux /proc/<pid>/stat without confusing spaces or parentheses in comm.
 * Field 22 (starttime) is indexed relative to the closing ')' token.
 */
object LinuxProcessIdentityReader {
    fun read(pid: Int, procRoot: File = File("/proc")): LinuxProcessIdentity? {
        if (pid <= 0) return null
        return runCatching {
            val stat = File(procRoot, "$pid/stat").readText()
            val closeParen = stat.lastIndexOf(')')
            require(closeParen > 0)
            val fields = stat.substring(closeParen + 1).trim().split(Regex("\\s+"))
            require(fields.size > 19)
            LinuxProcessIdentity(
                processId = pid,
                parentProcessId = fields[1].toInt(),
                processGroupId = fields[2].toInt(),
                startTimeTicks = fields[19].toLong(),
            )
        }.getOrNull()
    }
}
