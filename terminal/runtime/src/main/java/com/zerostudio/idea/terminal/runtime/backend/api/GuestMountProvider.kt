package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File

/**
 * Extension point supplying optional host-to-guest bind mounts.
 * Standalone hosts can pass [NoOpGuestMountProvider] or custom mounts without
 * coupling the runtime to ZeroStudio IDE directories.
 */
interface GuestMountProvider {
    val mountsDevelopmentEnvironmentRoot: Boolean get() = false
    fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount>
}

object NoOpGuestMountProvider : GuestMountProvider {
    override fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount> = emptyList()
}

object ZeroStudioGuestMountProvider : GuestMountProvider {
    override val mountsDevelopmentEnvironmentRoot: Boolean = true
    override fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount> =
        RuntimeGuestEnvironmentMounts.prepare(appFilesDirectory) + AndroidHostMounts.prepare(appFilesDirectory)
}