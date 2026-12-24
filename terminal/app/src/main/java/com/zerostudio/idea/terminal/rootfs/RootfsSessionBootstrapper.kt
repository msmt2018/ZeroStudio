package com.zerostudio.idea.terminal.rootfs

import android.content.Context
import android.os.Build
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.utils.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RootfsSessionLaunchConfig(
    val rootfsId: String,
    val distribution: String,
    val archiveFileName: String,
    val hostCommand: String,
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

        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in runtimeAssets }
            ?: error("No verified PRoot runtime is available for ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        val runtime = runtimeAssets.getValue(abi)
        val runtimeFiles = listOf(
            RuntimeFile(runtime.tallocName, runtime.tallocSha256, File(filesDir, "libtalloc.so.2")),
            RuntimeFile(runtime.prootName, runtime.prootSha256, File(filesDir, "proot")),
        )
        runtimeFiles.forEachIndexed { index, asset ->
            if (!asset.destination.isFile || !asset.destination.sha256().equals(asset.sha256, true)) {
                onStage("DOWNLOADING_RUNTIME")
                onLog("Downloading verified terminal runtime: ${asset.destination.name}")
                downloadVerified(
                    "$RUNTIME_RELEASE_BASE_URL/${asset.assetName}",
                    asset.destination,
                    asset.sha256
                ) { downloaded, total ->
                    onDownloadProgress(UbuntuRootfsDownloadProgress(downloaded, total))
                    val fraction = if (total > 0L) downloaded.toDouble() / total.toDouble() else 0.0
                    onProgress((index * 0.12f + fraction.toFloat() * 0.12f).coerceIn(0f, 0.24f))
                }
            } else {
                onLog("Reusing verified terminal runtime: ${asset.destination.name}")
            }
            asset.destination.setExecutable(asset.destination.name == "proot", false)
            onProgress((index + 1) * 0.12f)
        }

        val isDebian = workingMode == WorkingMode.DEBIAN || workingMode == WorkingMode.DEBIAN_ROOT
        val rootfsAlreadyReady = Rootfs.isFilesDownloaded(workingMode)
        val rootfsId: String
        val distribution: String
        val archiveName: String
        val catalogArtifact = Rootfs.rootfsArtifact(workingMode)
        if (catalogArtifact != null) {
            rootfsId = catalogArtifact.rootfsId
            distribution = catalogArtifact.distribution
            archiveName = catalogArtifact.localArchiveFileName
            val archive = File(filesDir, archiveName)
            if (rootfsAlreadyReady) {
                onLog("Reusing installed ${catalogArtifact.distribution} RootFS; archive download is not required")
            } else {
                onStage("DOWNLOADING_ROOTFS")
                onLog("Downloading ${catalogArtifact.distribution} ${catalogArtifact.release} RootFS archive")
                val result = RootfsDownloader.download(catalogArtifact, archive) { sample ->
                    onDownloadProgress(sample)
                    val fraction = if (sample.totalBytes > 0L) {
                        sample.downloadedBytes.toDouble() / sample.totalBytes.toDouble()
                    } else {
                        0.0
                    }
                    onProgress((0.24f + fraction.toFloat() * 0.76f).coerceIn(0f, 0.98f))
                }
                onStage("VERIFYING_ROOTFS")
                onLog(if (result.reusedExistingFile) "Reused verified RootFS archive" else "Downloaded and verified RootFS archive")
            }
        } else if (isDebian) {
            // Compatibility path for installations created before catalog URLs were persisted.
            val artifact = Rootfs.debianArtifact(workingMode)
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
        } else {
            error("Ubuntu RootFS artifact is unavailable for the selected version or ABI")
        }

        if (backendId == RootfsRuntimeBackend.PROROOT.id) {
            onLog("Verifying and installing ProRoot runtime")
            ProRootRuntime.installFromPackage(appContext)
        }

        val launcher = File(localBin, "init-glibc-host")
        appContext.assets.open("init-glibc-host.sh").use { input ->
            launcher.outputStream().use { output -> input.copyTo(output) }
        }
        check(launcher.setExecutable(true, false) || launcher.canExecute()) {
            "Unable to prepare the shared glibc RootFS bootstrap script"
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
            rootfsCommand?.takeIf(String::isNotBlank)?.let { put("TERMIX_ROOTFS_COMMAND", it) }
            putAll(extraEnvironmentOverrides)
        }
        onProgress(1f)
        onStage("CREATING_PTY")
        onLog("RootFS inputs are verified; installation will run inside terminal:app PTY")
        RootfsSessionLaunchConfig(
            rootfsId = rootfsId,
            distribution = distribution,
            archiveFileName = archiveName,
            hostCommand = "/system/bin/sh '${launcher.absolutePath}'",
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
        partial.delete()
        try {
            httpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                check(response.isSuccessful) { "Download failed with HTTP ${response.code}: $url" }
                val body = response.body ?: error("Download response is empty: $url")
                val total = body.contentLength().takeIf { it > 0L } ?: -1L
                var downloaded = 0L
                partial.outputStream().buffered().use { output ->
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
            val actual = partial.sha256()
            check(actual.equals(expectedSha256, true)) {
                "SHA-256 mismatch for ${destination.name}: expected $expectedSha256, got $actual"
            }
            if (destination.exists()) check(destination.delete()) {
                "Unable to replace stale archive: ${destination.absolutePath}"
            }
            check(partial.renameTo(destination)) {
                "Unable to activate verified archive: ${destination.absolutePath}"
            }
        } catch (error: Exception) {
            partial.delete()
            throw error
        }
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

    private data class RuntimeFile(val assetName: String, val sha256: String, val destination: File)
    private data class RuntimeAssets(
        val tallocName: String,
        val tallocSha256: String,
        val prootName: String,
        val prootSha256: String,
    )

    private companion object {
        const val RUNTIME_RELEASE_BASE_URL =
            "https://github.com/jeffusion/termix-runtime-binaries/releases/download/runtime-v1.0.0"
        val ROOTFS_MODES = setOf(
            WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT
        )
        val ROOT_MODE_MODES = setOf(WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN_ROOT)
        val runtimeAssets = mapOf(
            "x86_64" to RuntimeAssets(
                "libtalloc.so.2-x86_64", "cfa05bd07fb7e7fe2adda4a0309275d4e03e0102be368b02b800bba4b0cad4ae",
                "proot-x86_64", "eca2f07a87bd0ae4acb0547de867e43d08c176daa09ff9f59573e0a53c92011e"
            ),
            "arm64-v8a" to RuntimeAssets(
                "libtalloc.so.2-aarch64", "368262b345120a4e09ae961f4bda92e0cdfc18004145317f923abe403df6facf",
                "proot-aarch64", "f25ac0a0258e18671c699154cdc88001fbd1cbe09df75c960a1ee8dad29d88ae"
            ),
            "armeabi-v7a" to RuntimeAssets(
                "libtalloc.so.2-arm", "f7e46ad757494f73e1b2bfe4bab51b28176741e23c92be8924e4dc4a5ca6921e",
                "proot-arm", "2c1e1a6008aabedeb8f9404091e39624bdc21b0640ed846e12b141966a43dc72"
            ),
        )
    }
}
