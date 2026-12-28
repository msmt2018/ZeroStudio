package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.Closeable
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates Rootfs readers and writers across Android processes.
 *
 * Session processes hold a shared lease for the lifetime of every process that
 * can access the guest filesystem. Deployment holds an exclusive lease.
 * Kernel locks are released automatically after process death, so stale PID
 * records and heartbeat cleanup are not required.
 *
 * Java rejects overlapping locks within one process, including shared locks.
 * Local readers therefore share one OS shared lock and a reference count.
 * Lock acquisition is serialized per Rootfs, not globally, so a blocked writer
 * for one distribution cannot stall unrelated sessions.
 */
class RootfsLeaseManager(linuxSystemDirectory: File) : RuntimeRootfsLeaseProvider {
    private val lockDirectory = File(linuxSystemDirectory.canonicalFile, ".runtime-locks")

    init {
        check(lockDirectory.isDirectory || lockDirectory.mkdirs()) {
            "Unable to create Rootfs runtime lock directory: $lockDirectory"
        }
    }

    /**
     * Acquires a shared session lease without blocking the calling thread.
     * A Rootfs currently being installed is rejected so this can be called from
     * the terminal service's session-creation path without risking an ANR.
     */
    override fun acquireShared(rootfsId: String): Lease = acquire(rootfsId, shared = true, wait = false)

    /** Acquires exclusive ownership; callers must invoke this from an IO thread. */
    fun acquireExclusive(rootfsId: String): Lease = acquire(rootfsId, shared = false, wait = true)

    /**
     * Attempts exclusive ownership without waiting. Useful for UI-facing
     * catalog removal paths where blocking the caller would be unsafe.
     */
    fun tryAcquireExclusive(rootfsId: String): Lease? =
        acquireOrNull(rootfsId, shared = false, wait = false)

    private fun acquire(rootfsId: String, shared: Boolean, wait: Boolean): Lease =
        acquireOrNull(rootfsId, shared, wait)
            ?: throw IllegalStateException("Rootfs is currently in use or being modified: $rootfsId")

    private fun acquireOrNull(rootfsId: String, shared: Boolean, wait: Boolean): Lease? {
        require(rootfsId.matches(ROOTFS_ID_PATTERN)) {
            "Rootfs id contains unsupported characters"
        }
        val lockFile = File(lockDirectory, "${rootfsId.sha256()}.lock").canonicalFile
        require(lockFile.parentFile == lockDirectory.canonicalFile) {
            "Rootfs lock path escaped its managed directory"
        }

        val key = lockFile.absolutePath
        val monitor = lockMonitors.computeIfAbsent(key) { Any() }
        synchronized(monitor) {
            if (shared) {
                if (key in localExclusiveLocks) return null
                val current = localSharedLocks[key]
                if (current != null) {
                    current.references += 1
                    return Lease(this, key, shared = true, channel = null, fileLock = null)
                }
            } else {
                if (localSharedLocks[key] != null || key in localExclusiveLocks) return null
            }

            val channel = FileChannel.open(
                lockFile.toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE,
            )
            try {
                val fileLock = if (wait) {
                    channel.lock(0L, Long.MAX_VALUE, shared)
                } else {
                    channel.tryLock(0L, Long.MAX_VALUE, shared) ?: run {
                        channel.close()
                        return null
                    }
                }
                if (shared) {
                    localSharedLocks[key] = SharedLockState(channel, fileLock, references = 1)
                    return Lease(this, key, shared = true, channel = null, fileLock = null)
                }
                localExclusiveLocks.add(key)
                return Lease(this, key, shared = false, channel = channel, fileLock = fileLock)
            } catch (failure: Throwable) {
                channel.close()
                throw failure
            }
        }
    }

    private fun release(lease: Lease) {
        val monitor = lockMonitors.computeIfAbsent(lease.key) { Any() }
        synchronized(monitor) {
            if (lease.shared) {
                val state = localSharedLocks[lease.key] ?: return
                state.references -= 1
                if (state.references == 0) {
                    localSharedLocks.remove(lease.key)
                    runCatching { state.fileLock.release() }
                    runCatching { state.channel.close() }
                }
            } else {
                localExclusiveLocks.remove(lease.key)
                runCatching { lease.fileLock?.release() }
                runCatching { lease.channel?.close() }
            }
        }
    }

    class Lease internal constructor(
        private val owner: RootfsLeaseManager,
        internal val key: String,
        internal val shared: Boolean,
        internal val channel: FileChannel?,
        internal val fileLock: FileLock?,
    ) : Closeable {
        @Volatile
        private var closed = false

        override fun close() {
            synchronized(this) {
                if (closed) return
                closed = true
                owner.release(this)
            }
        }
    }

    private class SharedLockState(
        val channel: FileChannel,
        val fileLock: FileLock,
        var references: Int,
    )

    private companion object {
        val lockMonitors = ConcurrentHashMap<String, Any>()
        val localSharedLocks = ConcurrentHashMap<String, SharedLockState>()
        val localExclusiveLocks = ConcurrentHashMap.newKeySet<String>()
        val ROOTFS_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")
    }
}

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
}
