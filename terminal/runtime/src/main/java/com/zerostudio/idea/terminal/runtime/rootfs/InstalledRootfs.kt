package com.zerostudio.idea.terminal.runtime.rootfs

enum class RootfsInstallStatus {
    INSTALLING,
    INSTALLED,
    FAILED,
}

data class InstalledRootfs(
    val rootfsId: String,
    val distribution: String,
    val release: String,
    val architecture: String,
    val absolutePath: String,
    val backendId: String,
    val status: RootfsInstallStatus,
    val verified: Boolean,
    val installedAtEpochMillis: Long,
) {
    init {
        require(rootfsId.isNotBlank())
        require(distribution.isNotBlank())
        require(architecture.isNotBlank())
        require(absolutePath.isNotBlank())
        require(backendId.isNotBlank())
        require(installedAtEpochMillis >= 0L)
        require(status != RootfsInstallStatus.INSTALLED || verified) {
            "An installed Rootfs must pass integrity verification"
        }
    }
}
