package com.zerostudio.idea.terminal.ui.screens.terminal

import androidx.compose.runtime.mutableStateOf
import com.zerostudio.idea.terminal.libcommons.application
import com.zerostudio.idea.terminal.libcommons.archDir
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsArtifact
import com.zerostudio.idea.terminal.rootfs.DebianRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.DebianRootfsInstaller
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsArtifact
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsCatalog
import com.zerostudio.idea.terminal.rootfs.RootfsInstaller
import com.zerostudio.idea.terminal.settings.Settings
import java.io.File

/**
 * Compatibility facade for the terminal's environment state.
 *
 * Ubuntu/Debian artifact identity and ABI resolution are owned by the shared catalog;
 * this class only exposes app storage paths and readiness checks to existing UI.
 */
object Rootfs {
    val reTerminal: File = application!!.filesDir

    /** Shared app-private development tools, mounted into each Linux rootfs. */
    val developmentEnvironmentDir: File = reTerminal.parentFile
        ?.resolve("dev-environment")
        ?: error("Unable to resolve shared development environment directory")

    init {
        if (!reTerminal.exists() && !reTerminal.mkdirs()) {
            error("Unable to create terminal files directory: ${reTerminal.absolutePath}")
        }
    }

    var isDownloaded = mutableStateOf(isFilesDownloaded())

    fun ensureDevelopmentEnvironment() {
        listOf("bin", "jdk", "android-sdk", "rustup", "cargo", "gradle", "sdkman", "env.d", "env.d/sessions")
            .forEach { name ->
                val directory = developmentEnvironmentDir.resolve(name)
                if (!directory.exists() && !directory.mkdirs()) {
                    error("Unable to create shared development directory: ${directory.absolutePath}")
                }
            }
    }

    fun requiresRootfs(workingMode: Int = Settings.working_Mode): Boolean =
        workingMode != WorkingMode.ANDROID

    fun rootfsArtifact(
        workingMode: Int = Settings.working_Mode,
    ): RootfsArtifact? {
        if (workingMode !in setOf(
                WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT,
                WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT,
            )
        ) return null
        val resolved = if (Settings.use_custom_rootfs_url) {
            UbuntuRootfsCatalog.resolveCustom(
                url = Settings.custom_rootfs_url,
                supportedAndroidAbis = android.os.Build.SUPPORTED_ABIS,
            )
        } else {
            UbuntuRootfsCatalog.resolve(
                version = Settings.linux_distribution_version,
                supportedAndroidAbis = android.os.Build.SUPPORTED_ABIS,
            )
        }
        return resolved?.let { artifact ->
            if (artifact.distribution != "custom") artifact
            else artifact.copy(
                distribution = if (workingMode == WorkingMode.DEBIAN || workingMode == WorkingMode.DEBIAN_ROOT) {
                    "debian"
                } else {
                    "ubuntu"
                },
            )
        }
    }

    fun ubuntuArtifact(workingMode: Int = Settings.working_Mode): RootfsArtifact? =
        rootfsArtifact(workingMode)

    fun ubuntuRootfsDirectory(artifact: RootfsArtifact): File =
        reTerminal.resolve(artifact.rootfsRelativePath)

    fun isRootfsInstalled(artifact: RootfsArtifact): Boolean =
        RootfsInstaller.isInstalled(application!!, artifact)

    fun isUbuntuInstalled(artifact: RootfsArtifact): Boolean = isRootfsInstalled(artifact)

    fun debianArtifact(
        workingMode: Int = Settings.working_Mode,
    ): DebianRootfsArtifact? {
        if (workingMode != WorkingMode.DEBIAN && workingMode != WorkingMode.DEBIAN_ROOT) {
            return null
        }
        return DebianRootfsCatalog.resolve(
            version = Settings.debian_distribution_version,
            supportedAndroidAbis = android.os.Build.SUPPORTED_ABIS,
        )
    }

    fun debianRootfsDirectory(artifact: DebianRootfsArtifact): File =
        reTerminal.resolve(artifact.rootfsRelativePath)

    fun isDebianInstalled(artifact: DebianRootfsArtifact): Boolean =
        DebianRootfsInstaller.isInstalled(application!!, artifact)

    fun isFilesDownloaded(workingMode: Int = Settings.working_Mode): Boolean {
        if (!requiresRootfs(workingMode)) return true

        val baseReady = reTerminal.exists() &&
            reTerminal.child("proot").isFile &&
            reTerminal.child("libtalloc.so.2").isFile
        if (!baseReady) return false

        return when (workingMode) {
            WorkingMode.ARCH,
            WorkingMode.ARCH_ROOT -> {
                val archBase = archDir()
                val marker = archBase.parentFile?.child(".termix-arch-installed") ?: return false
                val hasEtc = archBase.child("etc").isDirectory ||
                    archBase.child("root").child("etc").isDirectory
                marker.isFile && hasEtc
            }

            WorkingMode.UBUNTU,
            WorkingMode.UBUNTU_ROOT,
            WorkingMode.DEBIAN,
            WorkingMode.DEBIAN_ROOT -> {
                val artifact = rootfsArtifact(workingMode) ?: return false
                isRootfsInstalled(artifact)
            }

            WorkingMode.DEBIAN,
            WorkingMode.DEBIAN_ROOT -> {
                val artifact = debianArtifact(workingMode) ?: return false
                isDebianInstalled(artifact)
            }

            else -> reTerminal.child("alpine.tar.gz").isFile
        }
    }
}
