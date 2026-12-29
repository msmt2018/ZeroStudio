package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

enum class RuntimeRootfsInstallStage { DOWNLOADING, DOWNLOADING_CHECKSUM, VERIFYING, EXTRACTING, INITIALIZING, INSTALLED }

data class RuntimeRootfsInstallProgress(
    val stage: RuntimeRootfsInstallStage,
    val bytesRead: Long = 0L,
    val totalBytes: Long? = null,
    val entriesExtracted: Int = 0,
    val currentEntry: String? = null,
    val message: String? = null,
)

class RuntimeRootfsArchiveInstaller(
    private val rootfsBaseDirectory: File,
    private val deploymentWorkspaceDirectory: File,
    private val patcher: RuntimeRootfsPatcher = RuntimeRootfsPatcher(),
    private val initializeRootfs: (String, File, String, String, Boolean, (RuntimeRootfsInstallProgress) -> Unit) -> Unit,
    private val archiveDownloaderFactory: (File) -> RootfsArchiveTransfer = { directory -> RootfsArchiveDownloader(directory) },
) {
    fun install(
        root: String,
        url: String,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit = {},
        expectedSha256: String? = null,
        checksumUrl: String? = null,
        backendId: String,
        architecture: String,
        rootAccessConfirmed: Boolean,
        verifyRootfs: (File) -> Unit = {},
    ) {
        val archiveUrl = validateArchiveUrl(url)
        val isLocalArchive = archiveUrl.startsWith("file:", ignoreCase = true)
        require(root.matches(Regex("[A-Za-z0-9._-]{1,128}"))) { "Invalid Rootfs id" }
        val canonicalWorkspaceBase = deploymentWorkspaceDirectory.canonicalFile
        check(canonicalWorkspaceBase.isDirectory || canonicalWorkspaceBase.mkdirs()) {
            "Unable to create Rootfs deployment workspace"
        }
        val workspacePath = File(canonicalWorkspaceBase, root)
        require(!Files.isSymbolicLink(workspacePath.toPath())) {
            "Rootfs deployment workspace must not be a symbolic link"
        }
        val workspace = workspacePath.canonicalFile
        require(workspace.parentFile == canonicalWorkspaceBase) {
            "Rootfs deployment workspace resolves outside its managed directory"
        }
        val tempDirectory = File(workspace, "tmp")
        require(!Files.isSymbolicLink(tempDirectory.toPath())) {
            "Rootfs temporary workspace must not be a symbolic link"
        }
        check(tempDirectory.isDirectory || tempDirectory.mkdirs()) {
            "Unable to create Rootfs temporary workspace"
        }
        val format = ArchiveFormat.fromUrl(archiveUrl)
        val tempDir = tempDirectory.canonicalFile
        require(tempDir.parentFile == workspace) {
            "Rootfs temporary workspace resolves outside its managed directory"
        }
        val stagingDir = File(tempDir, "rootfs-staging")
        val backupDir = File(tempDir, "rootfs-previous")
        val activationMarker = File(tempDir, "rootfs-activation.state")
        require(
            !Files.isSymbolicLink(stagingDir.toPath()) &&
                !Files.isSymbolicLink(backupDir.toPath()) &&
                !Files.isSymbolicLink(activationMarker.toPath()),
        ) { "Rootfs activation files must not be symbolic links" }
        val canonicalRootfsBase = rootfsBaseDirectory.canonicalFile
        val linuxPath = File(canonicalRootfsBase, root)
        require(!Files.isSymbolicLink(linuxPath.toPath())) {
            "Managed Rootfs directory must not be a symbolic link"
        }
        val linuxDir = linuxPath.canonicalFile
        require(!linuxDir.exists() || linuxDir.isDirectory) {
            "Managed Rootfs path exists but is not a directory"
        }
        require(linuxDir.parentFile == canonicalRootfsBase) {
            "Managed Rootfs directory resolves outside LinuxSystem"
        }

        var installationCommitted = false
        try {
            recoverInterruptedActivation(linuxDir, backupDir, activationMarker)
            stagingDir.deleteRecursively()
            check(stagingDir.mkdirs()) { "Unable to create Rootfs staging directory" }

            val archive: File = if (isLocalArchive) {
                val localFile = File(URI(archiveUrl)).canonicalFile
                require(localFile.isFile && localFile.canRead()) {
                    "Local Rootfs archive is missing or unreadable: ${localFile.absolutePath}"
                }
                onProgress(
                    RuntimeRootfsInstallProgress(
                        stage = RuntimeRootfsInstallStage.VERIFYING,
                        bytesRead = localFile.length(),
                        totalBytes = localFile.length(),
                        message = "Verifying local Rootfs archive",
                    ),
                )
                if (expectedSha256 != null) {
                    val actual = sha256Of(localFile)
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        throw IOException("Local Rootfs SHA-256 mismatch: expected $expectedSha256, got $actual")
                    }
                    onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.VERIFYING,
                            message = "Local archive SHA-256 verified",
                        ),
                    )
                } else {
                    onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.VERIFYING,
                            message = "Using local archive without expected SHA-256 digest",
                        ),
                    )
                }
                localFile
            } else {
                val archiveFileName = URI(archiveUrl).path.substringAfterLast('/')
                val download = archiveDownloaderFactory(tempDir).downloadAndVerify(
                    archiveUrl = archiveUrl,
                    checksumUrl = checksumUrl,
                    archiveFileName = archiveFileName,
                    expectedSha256 = expectedSha256,
                ) { transfer ->
                    val stage = when (transfer.stage) {
                        RootfsArchiveTransferStage.DOWNLOADING_ARCHIVE -> RuntimeRootfsInstallStage.DOWNLOADING
                        RootfsArchiveTransferStage.DOWNLOADING_CHECKSUM -> RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM
                        RootfsArchiveTransferStage.VERIFYING_ARCHIVE -> RuntimeRootfsInstallStage.VERIFYING
                    }
                    onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = stage,
                            bytesRead = transfer.bytesRead,
                            totalBytes = transfer.totalBytes,
                            message = transfer.message,
                        ),
                    )
                }
                when (download.checksumState) {
                    RootfsChecksumState.VERIFIED -> onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.VERIFYING,
                            message = "SHA256SUMS checksum verified",
                        ),
                    )
                    RootfsChecksumState.VERIFIED_FROM_CATALOG -> onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.VERIFYING,
                            message = "Catalog SHA-256 verified; optional SHA256SUMS was unavailable",
                        ),
                    )
                    RootfsChecksumState.SKIPPED_MISSING -> onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.VERIFYING,
                            message = "No SHA256SUMS file or catalog digest is available; continuing without checksum verification",
                        ),
                    )
                }
                download.archive
            }

            extractTar(archive, stagingDir, format, onProgress)
            validateRootfsLayout(stagingDir)

            check(!backupDir.exists()) {
                "An unrecovered Rootfs backup exists at ${backupDir.absolutePath}"
            }
            val hadPreviousRootfs = linuxDir.exists()
            writeActivationState(activationMarker, if (hadPreviousRootfs) "PREPARED:1" else "PREPARED:0")
            if (hadPreviousRootfs) {
                require(linuxDir.renameTo(backupDir)) {
                    "Failed to preserve the currently installed Rootfs"
                }
            }

            try {
                require(stagingDir.renameTo(linuxDir)) { "Failed to activate staged Rootfs" }
                patcher.patch(linuxDir)
                validateRootfsLayout(linuxDir)
                initializeRootfs(root, linuxDir, backendId, architecture, rootAccessConfirmed, onProgress)
                validateRootfsLayout(linuxDir)
                verifyRootfs(linuxDir)
                writeActivationState(activationMarker, "COMMITTED")
                installationCommitted = true
            } catch (failure: Throwable) {
                if (!installationCommitted) {
                    linuxDir.deleteRecursively()
                    if (backupDir.exists()) {
                        check(backupDir.renameTo(linuxDir)) {
                            "Rootfs activation failed and the previous Rootfs could not be restored; backup retained at ${backupDir.absolutePath}"
                        }
                    }
                    check(activationMarker.delete() || !activationMarker.exists()) {
                        "Rootfs activation failed; recovery marker retained at ${activationMarker.absolutePath}"
                    }
                }
                throw failure
            }
            onProgress(RuntimeRootfsInstallProgress(stage = RuntimeRootfsInstallStage.INSTALLED))
        } finally {
            if (installationCommitted && !isLocalArchive) {
                runCatching { archiveDownloaderFactory(tempDir).cleanup(archiveUrl, checksumUrl) }
            }
            stagingDir.deleteRecursively()
            if (installationCommitted) {
                if (backupDir.exists()) backupDir.deleteRecursively()
                if (!backupDir.exists()) activationMarker.delete()
            }
        }
    }

    internal fun patchExistingRootfs(rootfsDirectory: File) {
        require(rootfsDirectory.isDirectory) { "Existing Rootfs directory is missing: $rootfsDirectory" }
        patcher.patch(rootfsDirectory)
    }

    internal fun cleanupCachedArchive(root: String, archiveUrl: String, checksumUrl: String?) {
        if (archiveUrl.startsWith("file:", ignoreCase = true)) return
        val tempDirectory = managedTemporaryDirectory(root, create = false) ?: return
        archiveDownloaderFactory(tempDirectory).cleanup(archiveUrl, checksumUrl)
    }

    internal fun recoverInterruptedActivation(root: String, linuxDirectory: File) {
        val tempDirectory = managedTemporaryDirectory(root, create = false) ?: return
        recoverInterruptedActivation(
            linuxDirectory = linuxDirectory,
            backupDirectory = File(tempDirectory, "rootfs-previous"),
            marker = File(tempDirectory, "rootfs-activation.state"),
        )
    }

    private fun managedTemporaryDirectory(root: String, create: Boolean): File? {
        require(root.matches(Regex("[A-Za-z0-9._-]{1,128}"))) { "Invalid Rootfs id" }
        val base = deploymentWorkspaceDirectory.canonicalFile
        if (create) check(base.isDirectory || base.mkdirs()) {
            "Unable to create Rootfs deployment workspace"
        }
        val workspacePath = File(base, root)
        require(!Files.isSymbolicLink(workspacePath.toPath())) {
            "Rootfs deployment workspace must not be a symbolic link"
        }
        if (workspacePath.exists() && !workspacePath.isDirectory) {
            throw IOException("Rootfs deployment workspace is not a directory")
        }
        if (!workspacePath.exists() && !create) return null
        val workspace = workspacePath.canonicalFile
        require(workspace.parentFile == base) {
            "Rootfs deployment workspace resolves outside its managed directory"
        }
        val temporaryPath = File(workspace, "tmp")
        require(!Files.isSymbolicLink(temporaryPath.toPath())) {
            "Rootfs temporary workspace must not be a symbolic link"
        }
        if (!temporaryPath.exists() && !create) return null
        if (create) check(temporaryPath.isDirectory || temporaryPath.mkdirs()) {
            "Unable to create Rootfs temporary workspace"
        }
        val temporary = temporaryPath.canonicalFile
        require(temporary.parentFile == workspace) {
            "Rootfs temporary workspace resolves outside its managed directory"
        }
        return temporary
    }

    internal fun recoverInterruptedActivation(
        linuxDirectory: File,
        backupDirectory: File,
        marker: File,
    ) {
        if (!marker.isFile) {
            if (backupDirectory.exists() && !linuxDirectory.exists()) {
                check(backupDirectory.renameTo(linuxDirectory)) {
                    "Unable to restore interrupted Rootfs backup: ${backupDirectory.absolutePath}"
                }
            } else {
                check(!backupDirectory.exists()) {
                    "Rootfs backup exists without an activation journal; refusing to delete either copy"
                }
            }
            return
        }

        val state = runCatching { marker.readText(Charsets.UTF_8).trim() }
            .getOrElse { throw IOException("Unable to read Rootfs activation journal", it) }
        when (state) {
            "COMMITTED" -> {
                if (!linuxDirectory.exists() && backupDirectory.exists()) {
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Committed Rootfs is missing and the previous Rootfs could not be restored"
                    }
                } else if (!linuxDirectory.exists()) {
                    throw IOException("Committed Rootfs and its previous backup are both missing; activation journal retained")
                } else if (backupDirectory.exists()) {
                    check(backupDirectory.deleteRecursively() || !backupDirectory.exists()) {
                        "Committed Rootfs is active but its previous backup could not be cleaned"
                    }
                }
            }
            "PREPARED:0" -> {
                if (backupDirectory.exists()) {
                    linuxDirectory.deleteRecursively()
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Unable to restore an unexpected previous Rootfs backup"
                    }
                } else {
                    check(linuxDirectory.deleteRecursively() || !linuxDirectory.exists()) {
                        "Unable to remove uncommitted Rootfs created by interrupted activation"
                    }
                }
            }
            "PREPARED:1" -> {
                if (backupDirectory.exists()) {
                    linuxDirectory.deleteRecursively()
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Unable to roll back interrupted Rootfs activation"
                    }
                } else {
                    check(linuxDirectory.isDirectory) {
                        "Previous Rootfs and its activation backup are both missing"
                    }
                }
            }
            "PREPARED" -> {
                if (backupDirectory.exists()) {
                    linuxDirectory.deleteRecursively()
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Unable to roll back interrupted Rootfs activation"
                    }
                }
            }
            else -> throw IOException("Unknown Rootfs activation journal state '$state'; preserving all files for manual recovery")
        }
        check(marker.delete() || !marker.exists()) { "Unable to clear recovered Rootfs activation journal" }
    }

    internal fun writeActivationState(marker: File, state: String) {
        require(state == "PREPARED" || state == "PREPARED:0" || state == "PREPARED:1" || state == "COMMITTED")
        val temporary = File(marker.parentFile, marker.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(state.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    marker.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (failure: Exception) {
                throw IOException("Unable to atomically persist Rootfs activation journal", failure)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun validateArchiveUrl(value: String): String {
        val uri = URI(value)
        if (uri.scheme.equals("file", ignoreCase = true)) {
            require(uri.host.isNullOrBlank() && uri.rawQuery == null && uri.rawFragment == null) {
                "Local Rootfs archive URI contains unsupported components"
            }
            val file = File(uri).canonicalFile
            require(file.isFile && file.canRead()) {
                "Local Rootfs archive is missing or unreadable: ${file.absolutePath}"
            }
            return file.toURI().toASCIIString()
        }
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Rootfs archive URL must use HTTPS or file://"
        }
        require(uri.userInfo == null && uri.fragment == null && (uri.port == -1 || uri.port == 443)) {
            "Rootfs archive URL contains unsupported authority components"
        }
        return uri.toASCIIString()
    }

    private fun validateRootfsLayout(rootfs: File) {
        require(File(rootfs, "etc/os-release").isFile) {
            "Archive is not a Linux Rootfs: missing etc/os-release"
        }
        require(File(rootfs, "usr").isDirectory || File(rootfs, "bin").isDirectory) {
            "Archive is not a Linux Rootfs: missing usr/ or bin/"
        }
        val shellCandidates = listOf("bin/sh", "usr/bin/sh")
        require(shellCandidates.any { File(rootfs, it).canExecute() }) {
            "Rootfs does not contain an executable /bin/sh"
        }
    }

    internal fun extractTar(
        archive: File,
        targetDir: File,
        format: ArchiveFormat = ArchiveFormat.fromFile(archive),
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        RuntimeRootfsArchiveExtractor().extract(
            archive = archive,
            targetDirectory = targetDir,
            format = format,
            onEntry = { count, name ->
                onProgress(
                    RuntimeRootfsInstallProgress(
                        stage = RuntimeRootfsInstallStage.EXTRACTING,
                        entriesExtracted = count,
                        currentEntry = name,
                    ),
                )
            },
        )
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkInterrupted()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Rootfs install cancelled")
        }
    }

    enum class ArchiveFormat(val extension: String) {
        TAR_GZ("tar.gz") {
            override fun wrapStream(input: InputStream): InputStream =
                org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream(input)
        },
        TAR_XZ("tar.xz") {
            override fun wrapStream(input: InputStream): InputStream =
                org.apache.commons.compress.compressors.xz.XZCompressorInputStream.builder()
                    .setInputStream(input)
                    .setMemoryLimitKiB(XZ_MEMORY_LIMIT_KIB)
                    .get()
        };

        abstract fun wrapStream(input: InputStream): InputStream

        companion object {
            fun fromUrl(url: String): ArchiveFormat {
                val path = url.substringBefore('?').substringBefore('#')
                require(
                    path.endsWith(".tar.gz", ignoreCase = true) ||
                        path.endsWith(".tar.xz", ignoreCase = true) ||
                        path.endsWith(".tgz", ignoreCase = true) ||
                        path.endsWith(".txz", ignoreCase = true) ||
                        path.endsWith(".wsl", ignoreCase = true),
                ) { "Unsupported Rootfs archive format: $path" }
                return when {
                    path.endsWith(".tar.xz", ignoreCase = true) ||
                        path.endsWith(".txz", ignoreCase = true) -> TAR_XZ
                    else -> TAR_GZ
                }
            }

            fun fromFile(file: File): ArchiveFormat = fromUrl(file.name)

            private const val XZ_MEMORY_LIMIT_KIB = 128 * 1024
        }
    }
}