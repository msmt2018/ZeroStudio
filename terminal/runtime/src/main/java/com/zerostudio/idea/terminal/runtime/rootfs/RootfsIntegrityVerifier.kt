package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File
import me.rerere.workspace.rootfs.installer.ExpectedRootfsDistro
import me.rerere.workspace.rootfs.installer.RootfsValidationResult
import me.rerere.workspace.rootfs.installer.RootfsValidator

/**
 * Performs post-install validation before a Rootfs can enter the shared registry.
 *
 * Validation checks the guest distribution, ELF architecture, executable shell,
 * and the architecture-specific glibc loader. It does not execute guest binaries.
 */
class RootfsIntegrityVerifier(
    private val validator: RootfsValidator = RootfsValidator(),
) {
    fun verify(rootfsDirectory: File, request: DeploymentRequest): RootfsValidationResult {
        require(rootfsDirectory.isDirectory) {
            "Installed Rootfs directory is missing: ${rootfsDirectory.absolutePath}"
        }
        val expectedDistribution = when (request.distribution.lowercase()) {
            "ubuntu" -> ExpectedRootfsDistro.UBUNTU
            "debian" -> ExpectedRootfsDistro.DEBIAN
            else -> throw IllegalArgumentException(
                "Unsupported Rootfs distribution: ${request.distribution}",
            )
        }
        val result = validator.validate(
            root = rootfsDirectory,
            expectedDistro = expectedDistribution,
            expectedArchitecture = request.architecture.lowercase(),
        )
        check(result.valid) {
            "Rootfs integrity validation failed: ${result.errors.joinToString("; ")}"
        }
        return result
    }
}
