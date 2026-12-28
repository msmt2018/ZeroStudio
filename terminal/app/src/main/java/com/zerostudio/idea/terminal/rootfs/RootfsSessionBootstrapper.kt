package com.zerostudio.idea.terminal.rootfs

import com.zerostudio.idea.terminal.runtime.api.RootfsRuntimeBackend

import android.content.Context
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RootfsSessionLaunchConfig(
    val rootfsId: String,
    val distribution: String,
    val archiveFileName: String,
    val environmentOverrides: Map<String, String>,
)

class RootfsSessionBootstrapper(context: Context) {
    private val appContext = context.applicationContext
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .build()

    suspend fun prepare(
        workingMode: Int,
        backendId: String,
        rootfsCommand: String? = null,
        extraEnvironmentOverrides: Map<String, String> = emptyMap(),
        onProgress: (Float) -> Unit = {},
        onDownloadProgress: (UbuntuRootfsDownloadProgress) -> Unit = {},
        onStage: (String) -> Unit = {},
        onLog: (String) -> Unit = {},
    ): RootfsSessionLaunchConfig = withContext(Dispatchers.IO) {
        require(workingMode in ROOTFS_MODES) { "Only Ubuntu and Debian RootFS modes are supported" }
        require(backendId == RootfsRuntimeBackend.PROOT.id || backendId == RootfsRuntimeBackend.PROROOT.id) {
            "Unsupported RootFS backend: $backendId"
        }

        onStage("PREPARING_RUNTIME")
        TerminalRuntimeBootstrap.ensureInitialized(appContext)
        Environment.init(appContext)
        Rootfs.ensureDevelopmentEnvironment()

        val filesDir = appContext.filesDir
        val prefix = filesDir.parentFile ?: error("Unable to resolve Terminal PREFIX directory")
        val localBin = File(prefix, "local/bin").apply { mkdirs() }
        val localLib = File(prefix, "local/lib").apply { mkdirs() }
        val tempDir = File(prefix, "tmp/onboarding-rootfs").apply { mkdirs() }

        when (backendId) {
            RootfsRuntimeBackend.PROOT.id -> {
                val nativeLibDir = File(appContext.applicationInfo.nativeLibraryDir)
                val prootBinary = File(nativeLibDir, "libproot.so")
                val prootLoader = File(nativeLibDir, "libloader.so")
                check(prootBinary.isFile && prootBinary.canRead()) {
                    "terminal:proot native executable is missing: ${prootBinary.absolutePath}"
                }
                check(prootLoader.isFile && prootLoader.canRead()) {
                    "terminal:proot static loader is missing: ${prootLoader.absolutePath}"
                }
                onLog("Using bundled terminal:proot backend: ${prootBinary.absolutePath}")
            }
            RootfsRuntimeBackend.PROROOT.id -> {
                onLog("Preparing the selected ProRoot backend")
                ProRootRuntime.installFromPackage(appContext)
            }
        }
        onProgress(0.24f)

        val isDebian = workingMode == WorkingMode.DEBIAN || workingMode == WorkingMode.DEBIAN_ROOT
        val catalogArtifact = Rootfs.rootfsArtifact(workingMode)
        val legacyDebianArtifact = if (catalogArtifact == null && isDebian) {
            Rootfs.debianArtifact(workingMode)
        } else {
            null
        }
        // Rootfs readiness is independent of the PRoot runtime. A missing runtime
        // must not force a second download of an already-installed distribution.
        val rootfsAlreadyReady = when {
            catalogArtifact != null -> RootfsInstaller.isInstalled(appContext, catalogArtifact)
            legacyDebianArtifact != null -> DebianRootfsInstaller.isInstalled(appContext, legacyDebianArtifact)
            else -> false
        }
        val rootfsId: String
        val distribution: String
        val archiveName: String
        if (catalogArtifact != null) {
            rootfsId = catalogArtifact.rootfsId
            distribution = catalogArtifact.distribution
            archiveName = catalogArtifact.localArchiveFileName
            val archive = File(filesDir, archiveName)
            if (rootfsAlreadyReady) {
                onLog("Reusing installed ${catalogArtifact.distribution} RootFS; archive download is not required")
            } else {
                check(catalogArtifact.checksumRequired) {
                    "Rootfs installation is blocked because this archive has no mandatory SHA-256 checksum metadata"
                }
                onStage("DOWNLOADING_ROOTFS")
                onLog("Downloading ${catalogArtifact.distribution} ${catalogArtifact.release} RootFS archive")
                val result = RootfsDownloader.download(catalogArtifact, archive) { sample ->
                    onDownloadProgress(sample)
                    val fraction = if (sample.totalBytes > 0L) {
                        sample.downloadedBytes.toDouble() / sample.totalBytes.toDouble()
                    } else {
                        0.0
                    }
                    onProgress((0.24f + fraction.toFloat() * 0.56f).coerceIn(0f, 0.80f))
                }
                onStage("VERIFYING_ROOTFS")
                onLog(if (result.reusedExistingFile) "Reused verified RootFS archive" else "Downloaded and verified RootFS archive")
            }
            onProgress(0.82f)
            if (!rootfsAlreadyReady) {
                onStage("INSTALLING_ROOTFS")
                onLog("Extracting verified RootFS into ${catalogArtifact.rootfsRelativePath}")
                RootfsInstaller.install(
                    context = appContext,
                    artifact = catalogArtifact,
                    onLog = onLog,
                    runtimeBackend = backendId,
                    onStage = onStage
                )
                onLog("RootFS extraction, activation, APT update and base package installation completed")
            } else if (!RootfsInstaller.isInitialized(appContext, catalogArtifact)) {
                onStage("INITIALIZING_ROOTFS")
                onLog("RootFS was extracted previously; resuming directory activation, APT update and base package installation")
                RootfsInstaller.install(
                    context = appContext,
                    artifact = catalogArtifact,
                    runtimeBackend = backendId,
                    onLog = onLog,
                    initializeOnly = true,
                    onStage = onStage
                )
                onLog("Existing RootFS system initialization completed")
            } else {
                onLog("Reusing fully initialized RootFS; extraction and APT bootstrap skipped")
            }
            check(RootfsInstaller.isInitialized(appContext, catalogArtifact)) {
                "RootFS initialization marker is missing after installation"
            }
            onProgress(0.96f)
        } else if (isDebian) {
            // Compatibility path for installations created before catalog URLs were persisted.
            val artifact = legacyDebianArtifact
                ?: error("Debian RootFS artifact is unavailable for the selected ABI")
            rootfsId = artifact.rootfsId
            distribution = "debian"
            archiveName = artifact.localArchiveFileName
            val archive = File(filesDir, archiveName)
            if (rootfsAlreadyReady) {
                onLog("Reusing installed Debian RootFS; archive download is not required")
            } else if (!archive.isFile || !archive.sha256().equals(artifact.sha256, true)) {
                onStage("DOWNLOADING_ROOTFS")
                onLog("Downloading Debian ${artifact.release} RootFS archive")
                downloadVerified(artifact.downloadUrl, archive, artifact.sha256) { downloaded, total ->
                    onDownloadProgress(UbuntuRootfsDownloadProgress(downloaded, total))
                }
                onStage("VERIFYING_ROOTFS")
            } else {
                onLog("Reusing verified Debian RootFS archive")
            }
            onProgress(0.82f)
            if (!rootfsAlreadyReady) {
                onStage("INSTALLING_ROOTFS")
                onLog("Extracting verified Debian RootFS into ${artifact.rootfsRelativePath}")
                DebianRootfsInstaller.install(
                    context = appContext,
                    artifact = artifact,
                    archive = archive,
                    runtimeBackend = backendId,
                    onStage = onStage,
                    onLog = onLog
                )
                onLog("Debian Rootfs extraction, activation, APT update and base package installation completed")
            } else if (!DebianRootfsInstaller.isInitialized(appContext, artifact)) {
                onStage("INITIALIZING_ROOTFS")
                onLog("Resuming Debian Rootfs APT and runtime initialization")
                DebianRootfsInstaller.initialize(
                    context = appContext,
                    artifact = artifact,
                    runtimeBackend = backendId,
                    onStage = onStage,
                    onLog = onLog
                )
            } else {
                onLog("Reusing fully initialized Debian Rootfs; extraction and APT bootstrap skipped")
            }
            check(DebianRootfsInstaller.isInitialized(appContext, artifact)) {
                "Debian Rootfs initialization marker is missing after installation"
            }
            onProgress(0.96f)
        } else {
            error("Ubuntu RootFS artifact is unavailable for the selected version or ABI")
        }

        if (backendId == RootfsRuntimeBackend.PROROOT.id) {
            onLog("Verifying and installing ProRoot runtime")
            ProRootRuntime.installFromPackage(appContext)
        }

        val linker = if (File("/system/bin/linker64").isFile) "/system/bin/linker64" else "/system/bin/linker"
        val rootMode = workingMode in ROOT_MODE_MODES
        val overrides = linkedMapOf(
            "TERMIX_PREFIX" to prefix.absolutePath,
            "TERMIX_ROOTFS_ID" to rootfsId,
            "TERMIX_ROOTFS_DISTRIBUTION" to distribution,
            "TERMIX_ROOTFS_ARCHIVE" to archiveName,
            "TERMIX_ROOTFS_RUNTIME" to backendId,
            "TERMIX_ROOTFS_ROOT" to if (rootMode) "1" else "0",
            "TERMIX_ROOTFS_HOME" to if (rootMode) "/root" else "/home/zerostudio",
            "PROOT_TMP_DIR" to tempDir.absolutePath,
            "LD_LIBRARY_PATH" to "${filesDir.absolutePath}:${localLib.absolutePath}",
            "LINKER" to linker,
            "PATH" to "/system/bin:/system/xbin:${localBin.absolutePath}:${System.getenv("PATH").orEmpty()}",
        ).apply {
            rootfsCommand?.takeIf(String::isNotBlank)?.let {
                put("TERMIX_ROOTFS_COMMAND", it)
                put("TERMIX_ENSURE_TOOLCHAIN_PREREQUISITES", "1")
            }
            putAll(extraEnvironmentOverrides)
        }
        onProgress(1f)
        onStage("CREATING_PTY")
        onLog("RootFS is installed and validated; opening an interactive terminal:app session")
        RootfsSessionLaunchConfig(
            rootfsId = rootfsId,
            distribution = distribution,
            archiveFileName = archiveName,
            environmentOverrides = overrides,
        )
    }

    private suspend fun downloadVerified(
        url: String,
        destination: File,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ) {
        val coroutineContext = currentCoroutineContext()
        destination.parentFile?.let { parent ->
            check(parent.isDirectory || parent.mkdirs()) { "Unable to create archive directory: ${parent.absolutePath}" }
        }
        val partial = File(destination.parentFile, "${destination.name}.part")
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                val existingBytes = partial.length().coerceAtLeast(0L)
                val request = Request.Builder().url(url).apply {
                    if (existingBytes > 0L) header("Range", "bytes=$existingBytes-")
                }.build()
                val call = httpClient.newCall(request)
                val cancellationHandle = coroutineContext.job.invokeOnCompletion { cause ->
                    if (cause is kotlinx.coroutines.CancellationException) call.cancel()
                }
                try {
                    call.execute().use { response ->
                        if (response.code == 416 && existingBytes > 0L) {
                            val expectedLength = response.header("Content-Range")
                                ?.substringAfter("*/")?.toLongOrNull()
                            check(expectedLength != null && expectedLength == existingBytes) {
                                "Runtime resume offset length does not match the server archive"
                            }
                            onProgress(existingBytes, expectedLength)
                        } else {
                            check(response.isSuccessful) { "Download failed with HTTP ${response.code}: $url" }
                            val body = response.body ?: error("Download response is empty: $url")
                            val append = response.code == 206 && existingBytes > 0L
                            if (append) {
                                val range = response.header("Content-Range")
                                    ?: error("Resumed download response has no Content-Range: $url")
                                val start = Regex("^bytes (\\d+)-\\d+/(?:\\d+|\\*)$")
                                    .find(range)?.groupValues?.getOrNull(1)?.toLongOrNull()
                                check(start == existingBytes) {
                                    "Resumed download offset mismatch: expected $existingBytes, got $start"
                                }
                            }
                            val offset = if (append) existingBytes else 0L
                            val total = response.header("Content-Range")
                                ?.substringAfterLast('/')?.toLongOrNull()
                                ?: body.contentLength().takeIf { it > 0L }?.let { it + offset }
                                ?: -1L
                            var downloaded = offset
                            FileOutputStream(partial, append).buffered().use { output ->
                                body.byteStream().use { input ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        output.write(buffer, 0, count)
                                        downloaded += count
                                        onProgress(downloaded, total)
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    cancellationHandle.dispose()
                }
                val actual = partial.sha256()
                if (!actual.equals(expectedSha256, true)) {
                    partial.delete()
                    error("SHA-256 mismatch for ${destination.name}: expected $expectedSha256, got $actual")
                }
                if (destination.exists()) check(destination.delete()) {
                    "Unable to replace stale archive: ${destination.absolutePath}"
                }
                check(partial.renameTo(destination)) {
                    "Unable to activate verified archive: ${destination.absolutePath}"
                }
                return
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Preserve the partial archive so a later foreground attempt can resume it.
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                if (
                    error.message?.contains("SHA-256 mismatch", ignoreCase = true) == true ||
                    error.message?.contains("Content-Range", ignoreCase = true) == true ||
                    error.message?.contains("offset mismatch", ignoreCase = true) == true ||
                    error.message?.contains("resume offset", ignoreCase = true) == true
                ) {
                    partial.delete()
                }
                if (attempt < 2) kotlinx.coroutines.delay((attempt + 1) * 1_000L)
            }
        }
        throw lastError ?: IllegalStateException("Unable to download verified archive: $url")
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val ROOTFS_MODES = setOf(
            WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT
        )
        val ROOT_MODE_MODES = setOf(WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN_ROOT)

    }
}
