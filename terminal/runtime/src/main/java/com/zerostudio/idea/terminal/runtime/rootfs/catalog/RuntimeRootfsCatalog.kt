package com.zerostudio.idea.terminal.runtime.rootfs.catalog

import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import com.zerostudio.idea.terminal.runtime.deployment.newDeploymentTaskId
import java.io.File
import java.net.URI
import java.security.MessageDigest

enum class RuntimeRootfsArchitecture(
    val androidAbi: String,
    val canonicalArch: String,
    val aliases: Set<String>,
) {
    ARM64("arm64-v8a", "arm64", setOf("arm64", "aarch64", "arm64-v8a")),
    ARMHF("armeabi-v7a", "armhf", setOf("arm", "armhf", "armv7", "armv7l", "armeabi-v7a")),
    AMD64("x86_64", "amd64", setOf("x86_64", "amd64")),
    X86("x86", "i386", setOf("x86", "i386", "i686"));

    companion object {
        fun fromAndroidAbi(abi: String): RuntimeRootfsArchitecture? =
            entries.firstOrNull { it.androidAbi.equals(abi, ignoreCase = true) }

        fun fromSupportedAbis(abis: Array<String>): RuntimeRootfsArchitecture? =
            abis.firstNotNullOfOrNull(::fromAndroidAbi)

        fun fromToken(token: String): RuntimeRootfsArchitecture? =
            entries.firstOrNull { token.lowercase() in it.aliases }
    }
}

data class RuntimeRootfsCatalogItem(
    val rootfsId: String,
    val distribution: String,
    val release: String,
    val profile: String,
    val architecture: RuntimeRootfsArchitecture,
    val archiveUrl: String,
    val checksumUrl: String? = null,
    val expectedSha256: String? = null,
    val recommended: Boolean = false,
) {
    fun toDeploymentRequest(
        managedLinuxSystemDirectory: File,
        backendId: String = "proot",
        rootAccessConfirmed: Boolean = false,
        taskId: String = newDeploymentTaskId(),
    ): DeploymentRequest = DeploymentRequest(
        taskId = taskId,
        rootfsId = rootfsId,
        distribution = distribution,
        release = release,
        architecture = architecture.canonicalArch,
        archiveUrl = archiveUrl,
        expectedSha256 = expectedSha256,
        checksumUrl = checksumUrl,
        installationDirectory = File(managedLinuxSystemDirectory, rootfsId),
        backendId = backendId,
        rootAccessConfirmed = rootAccessConfirmed,
    )
}

object RuntimeRootfsCatalog {
    private val presets: List<RuntimeRootfsCatalogItem> = buildList {
        // Ubuntu WSL standard (Canonical official)
        listOf(RuntimeRootfsArchitecture.ARM64, RuntimeRootfsArchitecture.AMD64).forEach { arch ->
            add(
                RuntimeRootfsCatalogItem(
                    rootfsId = "ubuntu-24.04-standard-${arch.canonicalArch}",
                    distribution = "ubuntu",
                    release = "24.04",
                    profile = "wsl-standard",
                    architecture = arch,
                    archiveUrl = "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-${arch.canonicalArch}-24.04lts.rootfs.tar.gz",
                    checksumUrl = "https://cloud-images.ubuntu.com/wsl/releases/noble/current/SHA256SUMS",
                    recommended = true,
                ),
            )
            add(
                RuntimeRootfsCatalogItem(
                    rootfsId = "ubuntu-22.04-standard-${arch.canonicalArch}",
                    distribution = "ubuntu",
                    release = "22.04",
                    profile = "wsl-standard",
                    architecture = arch,
                    archiveUrl = "https://cloud-images.ubuntu.com/wsl/releases/jammy/current/ubuntu-jammy-wsl-${arch.canonicalArch}-wsl.rootfs.tar.gz",
                    checksumUrl = "https://cloud-images.ubuntu.com/wsl/releases/jammy/current/SHA256SUMS",
                ),
            )
        }
        // Ubuntu Base minimal (Canonical official)
        listOf(
            "24.04" to ("24.04.5" to "noble/release"),
            "22.04" to ("22.04.5" to "jammy/release"),
            "20.04" to ("20.04.5" to "20.04/release"),
        ).forEach { (release, pair) ->
            val (archiveVersion, path) = pair
            listOf(
                RuntimeRootfsArchitecture.ARM64,
                RuntimeRootfsArchitecture.ARMHF,
                RuntimeRootfsArchitecture.AMD64,
            ).forEach { arch ->
                add(
                    RuntimeRootfsCatalogItem(
                        rootfsId = "ubuntu-$release-minimal-${arch.canonicalArch}",
                        distribution = "ubuntu",
                        release = release,
                        profile = "minimal",
                        architecture = arch,
                        archiveUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/$path/ubuntu-base-$archiveVersion-base-${arch.canonicalArch}.tar.gz",
                        checksumUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/$path/SHA256SUMS",
                        recommended = release == "24.04",
                    ),
                )
            }
        }
        // Alpine 3.21.0 minirootfs (official)
        listOf(
            RuntimeRootfsArchitecture.ARM64 to "aarch64",
            RuntimeRootfsArchitecture.ARMHF to "armhf",
            RuntimeRootfsArchitecture.AMD64 to "x86_64",
            RuntimeRootfsArchitecture.X86 to "x86",
        ).forEach { (arch, alpineArch) ->
            add(
                RuntimeRootfsCatalogItem(
                    rootfsId = "alpine-3.21-${arch.canonicalArch}",
                    distribution = "alpine",
                    release = "3.21.0",
                    profile = "minirootfs",
                    architecture = arch,
                    archiveUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/$alpineArch/alpine-minirootfs-3.21.0-$alpineArch.tar.gz",
                    checksumUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.21/releases/$alpineArch/alpine-minirootfs-3.21.0-$alpineArch.tar.gz.sha256",
                ),
            )
        }
        // Arch Linux ARM (official mirror)
        listOf(
            RuntimeRootfsArchitecture.ARM64 to "aarch64",
            RuntimeRootfsArchitecture.ARMHF to "armv7",
        ).forEach { (arch, archLinuxAbi) ->
            add(
                RuntimeRootfsCatalogItem(
                    rootfsId = "arch-latest-${arch.canonicalArch}",
                    distribution = "arch",
                    release = "latest",
                    profile = "default",
                    architecture = arch,
                    archiveUrl = "https://mirrors.dotsrc.org/archlinuxarm/os/ArchLinuxARM-$archLinuxAbi-latest.tar.gz",
                ),
            )
        }
    }

    fun listForAbis(supportedAndroidAbis: Array<String>): List<RuntimeRootfsCatalogItem> {
        val supported = supportedAndroidAbis.mapNotNull(RuntimeRootfsArchitecture::fromAndroidAbi).toSet()
        return presets.filter { it.architecture in supported }
    }

    /**
     * Resolves an official Linux Containers (LXC) Debian Rootfs archive URL
     * (e.g. from :core:rootfs-catalog) without hardcoding an expiring snapshot date.
     */
    fun resolveDebianLxc(
        archiveUrl: String,
        supportedAndroidAbis: Array<String>,
        expectedSha256: String? = null,
    ): RuntimeRootfsCatalogItem? {
        val value = archiveUrl.trim()
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || !uri.host.equals("images.linuxcontainers.org", true)) return null
        val parts = uri.path.orEmpty().split('/').filter(String::isNotBlank)
        val debianIndex = parts.indexOf("debian")
        if (debianIndex < 0 || parts.lastOrNull() != "rootfs.tar.xz") return null
        val release = parts.getOrNull(debianIndex + 1) ?: return null
        val archToken = parts.getOrNull(debianIndex + 2) ?: return null
        val profile = parts.getOrNull(debianIndex + 3)?.takeIf { it == "default" || it == "cloud" } ?: return null
        val arch = RuntimeRootfsArchitecture.fromToken(archToken) ?: return null
        val deviceArchs = supportedAndroidAbis.mapNotNull(RuntimeRootfsArchitecture::fromAndroidAbi).toSet()
        if (arch !in deviceArchs) return null
        val digest = sha256Short(value)
        val directory = value.substringBefore('?').substringBefore('#').substringBeforeLast('/')
        return RuntimeRootfsCatalogItem(
            rootfsId = "debian-$release-$profile-${arch.canonicalArch}-$digest",
            distribution = "debian",
            release = release,
            profile = "lxc-$profile",
            architecture = arch,
            archiveUrl = value,
            checksumUrl = "$directory/SHA256SUMS",
            expectedSha256 = expectedSha256,
            recommended = profile == "default",
        )
    }

    fun resolveCustomHttps(
        url: String,
        supportedAndroidAbis: Array<String>,
        distributionHint: String = "custom",
    ): RuntimeRootfsCatalogItem? {
        val value = url.trim()
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        val path = uri.path.orEmpty()
        val lowerPath = path.lowercase()
        if (!(lowerPath.endsWith(".tar.gz") || lowerPath.endsWith(".tgz") ||
                lowerPath.endsWith(".tar.xz") || lowerPath.endsWith(".txz") ||
                lowerPath.endsWith(".wsl"))
        ) return null
        val archToken = Regex("(?i)(?:^|[^a-z0-9])(arm64|aarch64|armhf|armv7|amd64|x86_64|i386|x86)(?:[^a-z0-9]|$)")
            .find(path)?.groupValues?.getOrNull(1) ?: return null
        val arch = RuntimeRootfsArchitecture.fromToken(archToken) ?: return null
        val deviceArchs = supportedAndroidAbis.mapNotNull(RuntimeRootfsArchitecture::fromAndroidAbi).toSet()
        if (arch !in deviceArchs) return null
        val digest = sha256Short(value)
        val directory = value.substringBefore('?').substringBefore('#').substringBeforeLast('/')
        return RuntimeRootfsCatalogItem(
            rootfsId = "custom-$digest-${arch.canonicalArch}",
            distribution = distributionHint.ifBlank { "custom" }.lowercase(),
            release = "custom",
            profile = "custom-https",
            architecture = arch,
            archiveUrl = value,
            checksumUrl = "$directory/SHA256SUMS",
        )
    }

    fun resolveLocalArchive(
        archiveFile: File,
        architecture: RuntimeRootfsArchitecture,
        distribution: String = "custom",
        release: String = "local",
        expectedSha256: String? = null,
    ): RuntimeRootfsCatalogItem {
        val canonical = archiveFile.canonicalFile
        require(canonical.isFile && canonical.canRead()) {
            "Local Rootfs archive is missing or unreadable: ${canonical.absolutePath}"
        }
        val digest = sha256Short(canonical.absolutePath)
        return RuntimeRootfsCatalogItem(
            rootfsId = "local-$digest-${architecture.canonicalArch}",
            distribution = distribution.ifBlank { "custom" }.lowercase(),
            release = release.ifBlank { "local" },
            profile = "local-file",
            architecture = architecture,
            archiveUrl = canonical.toURI().toASCIIString(),
            expectedSha256 = expectedSha256,
        )
    }

    private fun sha256Short(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .take(6)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}