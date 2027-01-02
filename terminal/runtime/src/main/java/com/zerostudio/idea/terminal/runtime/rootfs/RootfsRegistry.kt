package com.zerostudio.idea.terminal.runtime.rootfs

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.FileNotFoundException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets

/**
 * Cross-process Rootfs catalog.
 *
 * A process-shared file lock serializes read/modify/write operations. AtomicFile
 * prevents readers from observing a partially-written registry after a crash.
 * Rootfs directory contents are not copied or owned by this registry.
 */
class RootfsRegistry internal constructor(
    context: Context,
    private val registryLockTimeoutMillis: Long,
) : RuntimeRootfsCatalog {
    constructor(context: Context) : this(context, DEFAULT_REGISTRY_LOCK_TIMEOUT_MILLIS)
    private val applicationContext = context.applicationContext
    private val directory = File(applicationContext.filesDir, "LinuxSystem/rootfs-registry")
    private val registryFile = AtomicFile(File(directory, "installed-rootfs.json"))
    private val lockFile = File(directory, "registry.lock")
    private val managedRootfsDirectory = File(applicationContext.filesDir, "LinuxSystem")
    private val leaseManager = RootfsLeaseManager(managedRootfsDirectory)

    init {
        require(registryLockTimeoutMillis > 0L) { "Registry lock timeout must be positive" }
        check(directory.exists() || directory.mkdirs()) {
            "Unable to create Rootfs registry directory: $directory"
        }
    }

    /**
     * Read-only catalog snapshots do not need the writer lock: AtomicFile exposes either the
     * previous complete registry or the newly committed complete registry. Avoiding the lock
     * keeps launcher readiness checks from waiting behind a deployment's registry transaction.
     */
    fun listInstalled(): List<InstalledRootfs> =
        readAll().values
            .filter { it.status == RootfsInstallStatus.INSTALLED && it.verified && isManagedDirectory(it.absolutePath) }
            .sortedBy { it.distribution + it.release + it.architecture }

    override fun findInstalled(rootfsId: String): InstalledRootfs? =
        readAll()[rootfsId]?.takeIf {
            it.status == RootfsInstallStatus.INSTALLED && it.verified && isManagedDirectory(it.absolutePath)
        }

    fun registerInstalling(rootfs: InstalledRootfs) = withRegistryLock {
        require(rootfs.status == RootfsInstallStatus.INSTALLING)
        require(isManagedDirectory(rootfs.absolutePath)) {
            "Rootfs staging path must be inside the managed LinuxSystem directory"
        }
        val records = readAll().toMutableMap()
        records[rootfs.rootfsId] = rootfs
        writeAll(records)
    }

    fun registerInstalled(rootfs: InstalledRootfs) = withRegistryLock {
        require(rootfs.status == RootfsInstallStatus.INSTALLED && rootfs.verified)
        val rootfsDirectory = File(rootfs.absolutePath).canonicalFile
        val managedDirectory = managedRootfsDirectory.canonicalFile
        require(rootfsDirectory.path.startsWith(managedDirectory.path + File.separator)) {
            "Rootfs path must be inside the managed LinuxSystem directory"
        }
        require(rootfsDirectory.isDirectory) {
            "Rootfs directory does not exist: ${rootfs.absolutePath}"
        }
        val records = readAll().toMutableMap()
        records[rootfs.rootfsId] = rootfs
        writeAll(records)
    }

    fun registerFailed(rootfs: InstalledRootfs) = withRegistryLock {
        require(rootfs.status == RootfsInstallStatus.FAILED)
        require(isManagedDirectory(rootfs.absolutePath)) {
            "Rootfs path must be inside the managed LinuxSystem directory"
        }
        val records = readAll().toMutableMap()
        records[rootfs.rootfsId] = rootfs
        writeAll(records)
    }

    /**
     * Removes the catalog entry only while holding exclusive Rootfs ownership.
     * Physical deletion must use the same exclusive lease around the delete.
     */
    fun remove(rootfsId: String): Boolean {
        val lease = leaseManager.tryAcquireExclusive(rootfsId)
            ?: throw IllegalStateException("Rootfs is in use by an active session: $rootfsId")
        return lease.use {
            withRegistryLock {
                val records = readAll().toMutableMap()
                val removed = records.remove(rootfsId) != null
                if (removed) writeAll(records)
                removed
            }
        }
    }

    private fun readAll(): Map<String, InstalledRootfs> {
        val json = try {
            registryFile.openRead().use { input ->
                input.readBytes().toString(StandardCharsets.UTF_8)
            }
        } catch (_: FileNotFoundException) {
            return emptyMap()
        }
        val array = JSONObject(json).optJSONArray("rootfs") ?: JSONArray()
        return buildMap {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val rootfs = InstalledRootfs(
                    rootfsId = item.getString("rootfsId"),
                    distribution = item.getString("distribution"),
                    release = item.optString("release"),
                    architecture = item.getString("architecture"),
                    absolutePath = item.getString("absolutePath"),
                    backendId = item.getString("backendId"),
                    status = RootfsInstallStatus.valueOf(item.getString("status")),
                    verified = item.getBoolean("verified"),
                    installedAtEpochMillis = item.getLong("installedAtEpochMillis"),
                )
                put(rootfs.rootfsId, rootfs)
            }
        }
    }

    private fun isManagedDirectory(path: String): Boolean = runCatching {
        val rootfsDirectory = File(path).canonicalFile
        val managedDirectory = managedRootfsDirectory.canonicalFile
        rootfsDirectory.path.startsWith(managedDirectory.path + File.separator) &&
            rootfsDirectory.isDirectory
    }.getOrDefault(false)

    private fun writeAll(records: Map<String, InstalledRootfs>) {
        val array = JSONArray()
        records.values.sortedBy { it.rootfsId }.forEach { rootfs ->
            array.put(
                JSONObject()
                    .put("rootfsId", rootfs.rootfsId)
                    .put("distribution", rootfs.distribution)
                    .put("release", rootfs.release)
                    .put("architecture", rootfs.architecture)
                    .put("absolutePath", rootfs.absolutePath)
                    .put("backendId", rootfs.backendId)
                    .put("status", rootfs.status.name)
                    .put("verified", rootfs.verified)
                    .put("installedAtEpochMillis", rootfs.installedAtEpochMillis),
            )
        }

        val output = registryFile.startWrite()
        try {
            output.write(JSONObject().put("schemaVersion", 1).put("rootfs", array).toString().toByteArray(StandardCharsets.UTF_8))
            registryFile.finishWrite(output)
        } catch (error: Throwable) {
            registryFile.failWrite(output)
            throw error
        }
    }

    private fun <T> withRegistryLock(block: () -> T): T = synchronized(processLock) {
        FileOutputStream(lockFile, true).use { lockStream ->
            val channel: FileChannel = lockStream.channel
            val deadlineNanos = System.nanoTime() + registryLockTimeoutMillis * NANOS_PER_MILLISECOND
            var lock: FileLock? = null

            while (lock == null) {
                lock = try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                }

                if (lock == null) {
                    if (System.nanoTime() >= deadlineNanos) {
                        throw IllegalStateException(
                            "Timed out waiting for the Rootfs registry lock after " +
                                "${registryLockTimeoutMillis}ms. Another process may still be " +
                                "updating the Rootfs registry.",
                        )
                    }
                    try {
                        Thread.sleep(REGISTRY_LOCK_POLL_MILLIS)
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IllegalStateException(
                            "Interrupted while waiting for the Rootfs registry lock",
                            interrupted,
                        )
                    }
                }
            }

            try {
                block()
            } finally {
                lock.release()
            }
        }
    }

    private companion object {
        const val DEFAULT_REGISTRY_LOCK_TIMEOUT_MILLIS = 15_000L
        const val REGISTRY_LOCK_POLL_MILLIS = 25L
        const val NANOS_PER_MILLISECOND = 1_000_000L
        val processLock = Any()
    }
}
