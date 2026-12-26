package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.Closeable
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * Coordinates Rootfs readers and writers across Android processes.
 *
 * Session processes hold a shared lease for the entire lifetime of every
 * process that can access the guest filesystem. Deployment and destructive
 * registry operations hold an exclusive lease. Kernel file locks are released
 * automatically if a process crashes, so stale PID records are not required.
 *
 * Multiple readers in one process share one OS FileLock because Java rejects
 * overlapping locks even when both are shared. The process-local reference
 * count only multiplexes that single shared OS lock; cross-process exclusion
 * remains enforced by the kernel.
 */
class RootfsLeaseManager(
    linuxSystemDirectory: File,
) {
    private val lockDirectory = File(linuxSystemDirectory.canonicalFile, ".runtime-locks")

    init {
        check(lockDirectory.isDirectory || lockDirectory.mkdirs()) {
            "Unable to create Rootfs runtime lock directory: $lockDirectory"
        }
    }

    /**
     * Acquires a shared lease. Keep the returned handle open until all guest
     * processes, PTYs and mount helpers using this Rootfs have terminated.
     */
    fun acquireShared(rootfsId: String): Lease = acquire(rootfsId, shared = true)

    /**
     * Acquires exclusive ownership for install, replacement or deletion.
     * This call blocks while another process holds a shared or exclusive lease.
     */
    fun acquireExclusive(rootfsId: String): Lease = acquire(rootfsId, shared = false)

    private fun acquire(rootfsId: String, shared: Boolean): Lease {
        require(rootfsId.matches(ROOTFS_ID_PATTERN)) {
            "Rootfs id contains unsupported characters"
        }
        val lockFile = File(lockDirectory, "${rootfsId.sha256()}.lock").canonicalFile
        require(lockFile.parentFile == lockDirectory.canonicalFile) {
            "Rootfs lock path escaped its managed directory"
        }

        synchronized(processMonitor) {
            val key = lockFile.absolutePath
            if (shared) {
                val current = localSharedLocks[key]
                if (current != null) {
                    current.references += 1
                    return Lease(this, key, shared = true, channel = null, fileLock = null)
                }
            } else {
                check(localSharedLocks[key] == null) {
                    "Rootfs is currently leased by a session in this process"
                }
            }

            val channel = FileChannel.open(
                lockFile.toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.READ,
                StandardOpenOption.WRITE,
            )
            try {
                val fileLock = channel.lock(0L, Long.MAX_VALUE, shared)
                if (shared) {
                    localSharedLocks[key] = SharedLockState(
                        channel = channel,
                        fileLock = fileLock,
                        references = 1,
                    )
                    return Lease(this, key, shared = true, channel = null, fileLock = null)
                }
                return Lease(this, key, shared = false, channel = channel, fileLock = fileLock)
            } catch (failure: Throwable) {
                channel.close()
                throw failure
            }
        }
    }

    private fun release(lease: Lease) {
        synchronized(processMonitor) {
            if (lease.shared) {
                val state = localSharedLocks[lease.key] ?: return
                state.references -= 1
                if (state.references == 0) {
                    localSharedLocks.remove(lease.key)
                    runCatching { state.fileLock.release() }
                    runCatching { state.channel.close() }
                }
            } else {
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
            if (closed) return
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
        val processMonitor = Any()
        val localSharedLocks = mutableMapOf<String, SharedLockState>()
        val ROOTFS_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")
    }
}

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
}
