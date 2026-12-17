package me.rerere.workspace.rootfs.installer

import java.io.File

data class RootfsInstallRequest(
    val archive: File,
    val destination: File,
    val expectedDistro: ExpectedRootfsDistro,
    val expectedArchitecture: String,
    val expectedSha256: String,
)

data class RootfsInstallResult(val rootfsDirectory: File, val validation: RootfsValidationResult)

/** Transactional install: verify and extract to staging, validate, then atomically swap. */
class RootfsInstaller(
    private val checksums: RootfsChecksumVerifier,
    private val extractor: RootfsExtractor,
    private val validator: RootfsValidator,
) {
    fun install(request: RootfsInstallRequest): RootfsInstallResult {
        require(request.archive.isFile) { "Archive is missing" }
        require(checksums.verify(request.archive, request.expectedSha256)) { "Rootfs SHA-256 verification failed" }
        val destination = request.destination.absoluteFile
        val parent = destination.parentFile ?: error("Rootfs destination must have a parent")
        check(parent.mkdirs() || parent.isDirectory) { "Cannot create Rootfs parent directory" }
        val staging = File(parent, destination.name + ".installing")
        val backup = File(parent, destination.name + ".previous")
        staging.deleteRecursively()
        backup.deleteRecursively()
        try {
            extractor.extract(request.archive, staging)
            val validation = validator.validate(staging, request.expectedDistro, request.expectedArchitecture)
            check(validation.valid) { "Rootfs validation failed: ${validation.errors.joinToString("; ")}" }
            if (destination.exists()) check(destination.renameTo(backup)) { "Cannot preserve previous Rootfs" }
            if (!staging.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination)
                error("Cannot activate staged Rootfs")
            }
            backup.deleteRecursively()
            return RootfsInstallResult(destination, validation)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            if (!destination.exists() && backup.exists()) backup.renameTo(destination)
            throw error
        }
    }
}
