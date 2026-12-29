package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.Closeable

/** Read-only installed Rootfs lookup used by session orchestration. */
interface RuntimeRootfsCatalog {
    fun findInstalled(rootfsId: String): InstalledRootfs?
}

/** Shared/exclusive Rootfs ownership contract used by runtime orchestration. */
interface RuntimeRootfsLeaseProvider {
    fun acquireShared(rootfsId: String): Closeable
}
