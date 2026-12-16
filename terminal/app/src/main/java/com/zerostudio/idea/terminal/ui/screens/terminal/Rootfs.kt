package com.zerostudio.idea.terminal.ui.screens.terminal

import android.os.Build
import androidx.compose.runtime.mutableStateOf
import com.zerostudio.idea.terminal.libcommons.application
import com.zerostudio.idea.terminal.libcommons.archDir
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.model.WorkingMode

/**
 * Maps Android ABI identifiers to the architecture names used by Ubuntu
 * rootfs archives. Unsupported ABIs are represented by null.
 */
private enum class UbuntuRootfsAbi(
    val androidAbi: String,
    val archiveAbi: String
) {
    ARM64("arm64-v8a", "arm64"),
    ARMHF("armeabi-v7a", "armhf"),
    I386("x86", "i386");

    companion object {
        fun fromAndroidAbi(abi: String): UbuntuRootfsAbi? =
            values().firstOrNull { it.androidAbi == abi }

        fun fromSupportedAbis(supportedAbis: Array<String>): UbuntuRootfsAbi? =
            supportedAbis.firstNotNullOfOrNull { fromAndroidAbi(it) }
    }
}

/**
 * Immutable description of the rootfs archive selected for a working mode.
 */
private data class RootfsArtifact(
    val distribution: Distribution,
    val version: String? = null,
    val abi: String? = null
) {
    enum class Distribution {
        ALPINE,
        ARCH,
        UBUNTU
    }

    fun fileName(): String = when (distribution) {
        Distribution.ALPINE -> "alpine.tar.gz"
        Distribution.ARCH -> "arch.tar.gz"
        Distribution.UBUNTU -> {
            require(!version.isNullOrBlank()) { "Ubuntu version must not be blank" }
            require(!abi.isNullOrBlank()) { "Ubuntu ABI must not be blank" }
            "ubuntu-${version}-${abi}.tar.gz"
        }
    }
}

object Rootfs {
    val reTerminal = application!!.filesDir

    init {
        if (!reTerminal.exists()) {
            reTerminal.mkdirs()
        }
    }

    var isDownloaded = mutableStateOf(isFilesDownloaded())

    fun requiresRootfs(workingMode: Int = Settings.working_Mode): Boolean {
        return workingMode != WorkingMode.ANDROID
    }

    /**
     * Returns the first device ABI supported by the Ubuntu rootfs archive set.
     */
    private fun ubuntuRootfsAbi(): String? {
        return UbuntuRootfsAbi
            .fromSupportedAbis(Build.SUPPORTED_ABIS)
            ?.archiveAbi
    }

    private fun rootfsArtifact(workingMode: Int): RootfsArtifact? {
        return when (workingMode) {
            WorkingMode.ARCH,
            WorkingMode.ARCH_ROOT -> RootfsArtifact(RootfsArtifact.Distribution.ARCH)

            WorkingMode.UBUNTU,
            WorkingMode.UBUNTU_ROOT -> {
                val abi = ubuntuRootfsAbi() ?: return null
                val version = Settings.linux_distribution_version
                    .trim()
                    .lowercase()
                    .replace(Regex("\\s+"), "-")
                    .takeIf { it.isNotBlank() }
                    ?: return null

                RootfsArtifact(
                    distribution = RootfsArtifact.Distribution.UBUNTU,
                    version = version,
                    abi = abi
                )
            }

            WorkingMode.ALPINE,
            WorkingMode.ALPINE_ROOT -> RootfsArtifact(RootfsArtifact.Distribution.ALPINE)

            else -> RootfsArtifact(RootfsArtifact.Distribution.ALPINE)
        }
    }

    private fun rootfsFileName(workingMode: Int): String? {
        return rootfsArtifact(workingMode)?.fileName()
    }

    fun isFilesDownloaded(workingMode: Int = Settings.working_Mode): Boolean {
        if (!requiresRootfs(workingMode)) {
            return true
        }

        val baseReady = reTerminal.exists() &&
            reTerminal.child("proot").exists() &&
            reTerminal.child("libtalloc.so.2").exists()

        if (!baseReady) {
            return false
        }

        if (workingMode == WorkingMode.ARCH || workingMode == WorkingMode.ARCH_ROOT) {
            val archBase = archDir()
            val marker = archBase.parentFile?.child(".termix-arch-installed") ?: return false
            val hasEtc = archBase.child("etc").exists() ||
                archBase.child("root").child("etc").exists()
            return marker.exists() && hasEtc
        }

        val fileName = rootfsFileName(workingMode) ?: return false
        return reTerminal.child(fileName).exists()
    }
}
