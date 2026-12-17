package com.zerostudio.idea.terminal.rootfs

import java.net.URI
import java.security.MessageDigest

/**
 * A single source of truth for Android ABI -> Ubuntu archive architecture.
 *
 * Keep this mapping shared by the downloader, installer, Rootfs state and
 * terminal session environment. Never derive the rootfs ID independently.
 */
enum class RootfsArchitecture(
    val androidAbi: String,
    val ubuntuArchiveAbi: String,
) {
    ARM64("arm64-v8a", "arm64"),
    ARMHF("armeabi-v7a", "armhf"),
    AMD64("x86_64", "amd64");

    companion object {
        fun fromAndroidAbi(abi: String): RootfsArchitecture? =
            entries.firstOrNull { it.androidAbi == abi }

        fun fromSupportedAbis(supportedAbis: Array<String>): RootfsArchitecture? =
            supportedAbis.firstNotNullOfOrNull { abi -> fromAndroidAbi(abi) }
    }
}

/** Immutable, fully resolved Ubuntu or Debian RootFS archive artifact. */
data class RootfsArtifact(
    val release: String,
    val archiveVersion: String,
    val releasePath: String,
    val architecture: RootfsArchitecture,
    val archiveFileName: String,
    val localArchiveFileName: String,
    val downloadUrl: String,
    val checksumUrl: String,
    val rootfsId: String,
    val checksumRequired: Boolean = true,
    val distribution: String = "ubuntu",
) {
    val isDebian: Boolean get() = distribution == "debian"
    val rootfsRelativePath: String
        get() = "LinuxSystem/$rootfsId"

    val readyMarkerName: String
        get() = ".zerostudio-rootfs-ready"
}

typealias UbuntuRootfsArtifact = RootfsArtifact

/**
 * Ubuntu and Debian Rootfs catalogue.
 *
 * LTS versions prefer Canonical's standard WSL userland. Ubuntu Base minimal
 * releases and daily snapshots remain selectable explicitly. SHA256SUMS is
 * resolved from the same official release directory.
 */
data class TerminalRootfsSourceGroup(val id: String, val title: String, val description: String)

object UbuntuRootfsCatalog {
    private const val BASE_URL = "https://cdimage.ubuntu.com/ubuntu-base/releases"

    val sourceGroups = listOf(
        TerminalRootfsSourceGroup("ubuntu-wsl-standard", "Ubuntu WSL · 标准版", "Canonical Ubuntu WSL Cloud Images"),
        TerminalRootfsSourceGroup("ubuntu-base-minimal", "Ubuntu Base · 最小版", "Canonical Ubuntu Base；安装后初始化 APT"),
        TerminalRootfsSourceGroup("debian-lxc-default", "Debian LXC · Default 标准版", "Linux Containers Debian default Rootfs"),
        TerminalRootfsSourceGroup("debian-lxc-cloud", "Debian LXC · Cloud 版", "Linux Containers Debian cloud Rootfs"),
    )

    fun sourceId(version: String): String = when {
        version.startsWith("Debian ", ignoreCase = true) && version.contains("Cloud", ignoreCase = true) -> "debian-lxc-cloud"
        version.startsWith("Debian ", ignoreCase = true) -> "debian-lxc-default"
        version.contains("/debian/", ignoreCase = true) && version.contains("/cloud/", ignoreCase = true) -> "debian-lxc-cloud"
        version.contains("/debian/", ignoreCase = true) -> "debian-lxc-default"
        version.endsWith("-wsl", ignoreCase = true) || version == "22.04" || version == "24.04" -> "ubuntu-wsl-standard"
        else -> "ubuntu-base-minimal"
    }

    fun versions(groupId: String): List<String> = supportedVersions.filter { sourceId(it) == groupId }

    fun isRecommended(version: String): Boolean = version == "24.04-minimal" || version == "24.04" || version == "Debian 13 Trixie"

    private data class Release(
        val id: String,
        val archiveVersion: String,
        val path: String,
        val supportedAbis: Set<RootfsArchitecture>,
    )

    private val allArchitectures = setOf(
        RootfsArchitecture.ARM64,
        RootfsArchitecture.ARMHF,
        RootfsArchitecture.AMD64,
    )

    private val wslArchitectures = setOf(
        RootfsArchitecture.ARM64,
        RootfsArchitecture.AMD64,
    )

    private val debianArchitectures = setOf(RootfsArchitecture.ARM64)

    private val releases = listOf(
        // Standard WSL userlands are the default for supported LTS releases.
        Release("22.04", "jammy", "wsl/releases/jammy/current", wslArchitectures),
        Release("24.04", "noble", "wsl/releases/noble/current", wslArchitectures),
        Release("kinetic-wsl", "kinetic", "wsl/kinetic/current", wslArchitectures),
        Release("lunar-wsl", "lunar", "wsl/lunar/current", wslArchitectures),
        Release("mantic-wsl", "mantic", "wsl/mantic/current", wslArchitectures),

        // Minimal Ubuntu Base archives remain selectable explicitly.
        Release("14.04.6", "14.04.6", "14.04.6/release", allArchitectures),
        Release("16.04", "16.04.6", "16.04/release", allArchitectures),
        Release("18.04", "18.04.5", "18.04/release", allArchitectures),
        Release("20.04", "20.04.5", "20.04/release", allArchitectures),
        Release("22.04-minimal", "22.04.5", "jammy/release", allArchitectures),
        Release("24.04-minimal", "24.04.5", "noble/release", allArchitectures),
        Release("25.10", "25.10", "25.10/release", allArchitectures),
        Release("26.04", "26.04.1", "26.04/release", allArchitectures),
        Release("26.10 snapshot-1", "26.10-snapshot1", "26.10/release/snapshot-1", allArchitectures),
        Release("26.10 snapshot-2", "26.10-snapshot2", "26.10/release/snapshot-2", allArchitectures),
        Release("26.10 snapshot-3", "26.10-snapshot3", "26.10/release/snapshot-3", allArchitectures),
        Release("26.10 snapshot-4", "26.10-snapshot4", "26.10/release/snapshot-4", allArchitectures),
        Release("27.04 snapshot-1", "27.04-snapshot1", "27.04/release/snapshot-1", allArchitectures),

        // Rolling daily Ubuntu Base builds present in the supplied source index.
        Release("bionic-daily", "bionic", "bionic/daily/current", allArchitectures),
        Release("focal-daily", "focal", "focal/daily/current", allArchitectures),
        Release("jammy-daily", "jammy", "jammy/daily/current", allArchitectures),
        Release("noble-daily", "noble", "noble/daily/current", allArchitectures),
        Release("resolute-daily", "resolute", "resolute/daily/current", allArchitectures),
        Release("stonking-daily", "stonking", "stonking/daily/current", allArchitectures),
        Release("tenacious-daily", "tenacious", "tenacious/daily/current", allArchitectures),

        // Debian LXC Rootfs archives. Date-stamped paths are taken from the
        // merged source index; each archive is a rootfs.tar.xz file.
        Release("Debian 13 Trixie", "13", "debian/trixie/arm64/default/20261213_05%3A24", debianArchitectures),
        Release("Debian 13 Trixie Cloud", "13", "debian/trixie/arm64/cloud/20261213_05%3A24", debianArchitectures),
        Release("Debian 12 Bookworm", "12", "debian/bookworm/arm64/default/20261213_05%3A24", debianArchitectures),
        Release("Debian 12 Bookworm Cloud", "12", "debian/bookworm/arm64/cloud/20261213_05%3A24", debianArchitectures),
        Release("Debian 14 Forky", "14", "debian/forky/arm64/default/20261213_05%3A24", debianArchitectures),
        Release("Debian 14 Forky Cloud", "14", "debian/forky/arm64/cloud/20261213_05%3A24", debianArchitectures),
    )

    val supportedVersions: List<String> = releases.map(Release::id)

    fun resolve(
        version: String,
        supportedAndroidAbis: Array<String>,
    ): UbuntuRootfsArtifact? {
        if (version.trim().startsWith("https://", ignoreCase = true)) {
            return resolveCatalogUrl(version, supportedAndroidAbis)
        }
        val release = releases.firstOrNull { it.id == version.trim() } ?: return null
        val architecture = RootfsArchitecture.fromSupportedAbis(supportedAndroidAbis)
            ?.takeIf { it in release.supportedAbis }
            ?: return null

        return createArtifact(release, architecture)
    }

    fun resolve(
        version: String,
        androidAbi: String,
    ): UbuntuRootfsArtifact? {
        if (version.trim().startsWith("https://", ignoreCase = true)) {
            val architecture = RootfsArchitecture.fromAndroidAbi(androidAbi) ?: return null
            return resolveCatalogUrl(version, architecture)
        }
        val release = releases.firstOrNull { it.id == version.trim() } ?: return null
        val architecture = RootfsArchitecture.fromAndroidAbi(androidAbi)
            ?.takeIf { it in release.supportedAbis }
            ?: return null

        return createArtifact(release, architecture)
    }

    fun rootfsId(version: String, supportedAndroidAbis: Array<String>): String? =
        resolve(version, supportedAndroidAbis)?.rootfsId

    private fun resolveCatalogUrl(url: String, supportedAndroidAbis: Array<String>): UbuntuRootfsArtifact? {
        val architecture = RootfsArchitecture.fromSupportedAbis(supportedAndroidAbis) ?: return null
        return resolveCatalogUrl(url, architecture)
    }

    private fun resolveCatalogUrl(url: String, architecture: RootfsArchitecture): UbuntuRootfsArtifact? {
        val value = url.trim()
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        val parts = uri.path.orEmpty().split('/').filter(String::isNotBlank)
        val fileName = parts.lastOrNull() ?: return null
        val host = uri.host.lowercase()
        val path = uri.path.orEmpty()
        val distro: String
        val release: String
        val profile: String
        val extension: String
        val archiveArch = when {
            host == "images.linuxcontainers.org" -> parts.getOrNull(parts.indexOf("debian") + 2)
            else -> Regex("(arm64|armhf|amd64|i386|ppc64el|powerpc|s390x|riscv64|loong64)")
                .find(fileName.lowercase())?.value
        } ?: return null
        if (archiveArch != architecture.ubuntuArchiveAbi) return null

        when {
            host == "cdimage.ubuntu.com" && "ubuntu-base" in parts && fileName.endsWith(".tar.gz") -> {
                val i = parts.indexOf("ubuntu-base")
                distro = "ubuntu"
                release = if (parts.getOrNull(i + 1) == "releases") parts.getOrNull(i + 2) ?: return null
                    else parts.getOrNull(i + 1) ?: return null
                profile = "minimal"
                extension = "tar.gz"
            }
            host == "cloud-images.ubuntu.com" && "wsl" in parts && fileName.endsWith(".rootfs.tar.gz") -> {
                val i = parts.indexOf("wsl")
                distro = "ubuntu"
                release = if (parts.getOrNull(i + 1) == "releases") parts.getOrNull(i + 2) ?: return null
                    else parts.getOrNull(i + 1) ?: return null
                profile = "standard"
                extension = "tar.gz"
            }
            host == "images.linuxcontainers.org" && "debian" in parts && fileName == "rootfs.tar.xz" -> {
                val i = parts.indexOf("debian")
                distro = "debian"
                release = parts.getOrNull(i + 1) ?: return null
                profile = parts.getOrNull(i + 3)?.takeIf { it == "default" || it == "cloud" } ?: return null
                extension = "tar.xz"
            }
            else -> return null
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .take(6).joinToString("") { "%02x".format(it) }
        val id = "$distro-$release-$profile-${architecture.ubuntuArchiveAbi}-$digest"
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
        val directory = value.substringBefore('?').substringBefore('#').substringBeforeLast('/')
        return UbuntuRootfsArtifact(
            release = release,
            archiveVersion = release,
            releasePath = path.substringBeforeLast('/'),
            architecture = architecture,
            archiveFileName = fileName,
            localArchiveFileName = "$id.$extension",
            downloadUrl = value,
            checksumUrl = "$directory/SHA256SUMS",
            rootfsId = id,
            checksumRequired = true,
            distribution = distro,
        )
    }

    fun resolveCustom(
        url: String,
        supportedAndroidAbis: Array<String>,
    ): UbuntuRootfsArtifact? {
        val architecture = RootfsArchitecture.fromSupportedAbis(supportedAndroidAbis) ?: return null
        return resolveCustom(url, architecture)
    }

    fun resolveCustom(url: String, androidAbi: String): UbuntuRootfsArtifact? {
        val architecture = RootfsArchitecture.fromAndroidAbi(androidAbi) ?: return null
        return resolveCustom(url, architecture)
    }

    private fun resolveCustom(url: String, architecture: RootfsArchitecture): UbuntuRootfsArtifact? {
        val value = url.trim()
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        val archivePath = uri.path.orEmpty()
        val path = archivePath.lowercase()
        if (!(path.endsWith(".tar.gz") || path.endsWith(".tgz") ||
                path.endsWith(".tar.xz") || path.endsWith(".txz")
            )
        ) return null
        val archiveFileName = archivePath.substringAfterLast('/')
        if (archiveFileName.isBlank() || archiveFileName == "." || archiveFileName == "..") return null

        // A custom URL must identify the guest architecture explicitly. Inferring
        // it only from the Android host ABI can silently install an incompatible
        // userspace archive (especially for generic names such as rootfs.tar.xz).
        val declaredArchitecture = Regex(
            "(?i)(?:^|[^a-z0-9])(arm64|armhf|amd64|i386)(?:[^a-z0-9]|$)"
        ).find(archivePath)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        if (declaredArchitecture != architecture.ubuntuArchiveAbi) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
        val safeName = archiveFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val localVersion = "custom-$digest"
        val releaseUrl = value.substringBefore('?').substringBefore('#').substringBeforeLast('/')
        return UbuntuRootfsArtifact(
            release = "Custom",
            archiveVersion = "custom",
            releasePath = releaseUrl,
            architecture = architecture,
            archiveFileName = archiveFileName,
            localArchiveFileName = "$localVersion-$safeName",
            downloadUrl = value,
            checksumUrl = "$releaseUrl/SHA256SUMS",
            rootfsId = "$localVersion-${architecture.ubuntuArchiveAbi}",
            // Custom origins are allowed, but archives are never installed
            // without a matching SHA256SUMS entry from that origin.
            checksumRequired = true,
            distribution = if (uri.host.equals("images.linuxcontainers.org", true) && path.contains("/debian/")) "debian" else "custom",
        )
    }

    private fun createArtifact(
        release: Release,
        architecture: RootfsArchitecture,
    ): UbuntuRootfsArtifact {
        val isWsl = release.path.startsWith("wsl/")
        val isDebian = release.path.startsWith("debian/")
        val archiveFileName = when {
            isDebian -> "rootfs.tar.xz"
            isWsl && release.archiveVersion == "noble" ->
                "ubuntu-noble-wsl-${architecture.ubuntuArchiveAbi}-24.04lts.rootfs.tar.gz"
            isWsl ->
                "ubuntu-${release.archiveVersion}-wsl-${architecture.ubuntuArchiveAbi}-wsl.rootfs.tar.gz"
            release.path.endsWith("/daily/current") ->
                "${release.archiveVersion}-base-${architecture.ubuntuArchiveAbi}.tar.gz"
            else ->
                "ubuntu-base-${release.archiveVersion}-base-${architecture.ubuntuArchiveAbi}.tar.gz"
        }
        val localVersion = if (isDebian) {
            release.id.removePrefix("Debian ").trim().lowercase().replace(Regex("\\s+"), "-")
        } else {
            release.id.trim().lowercase().replace(Regex("\\s+"), "-")
        }
        val profile = when {
            isWsl -> "standard"
            isDebian && release.path.contains("/cloud/") -> "cloud"
            isDebian -> "default"
            else -> "minimal"
        }
        val profileSuffix = when {
            isDebian || isWsl -> "-$profile"
            localVersion.endsWith("-minimal") -> ""
            else -> "-$profile"
        }
        val distroPrefix = if (isDebian) "debian" else "ubuntu"
        val extension = if (isDebian) "tar.xz" else "tar.gz"
        val localArchiveFileName =
            "$distroPrefix-$localVersion$profileSuffix-${architecture.ubuntuArchiveAbi}.$extension"
        val rootfsId =
            "$distroPrefix-$localVersion$profileSuffix-${architecture.ubuntuArchiveAbi}"
        val releaseUrl = when {
            isWsl -> "https://cloud-images.ubuntu.com/${release.path}"
            isDebian -> "https://images.linuxcontainers.org/images/${release.path}"
            release.path.endsWith("/daily/current") -> "https://cdimage.ubuntu.com/ubuntu-base/${release.path}"
            else -> "$BASE_URL/${release.path}"
        }

        return UbuntuRootfsArtifact(
            release = release.id,
            archiveVersion = release.archiveVersion,
            releasePath = release.path,
            architecture = architecture,
            archiveFileName = archiveFileName,
            localArchiveFileName = localArchiveFileName,
            downloadUrl = "$releaseUrl/$archiveFileName",
            checksumUrl = "$releaseUrl/SHA256SUMS",
            rootfsId = rootfsId,
            distribution = if (isDebian) "debian" else "ubuntu",
        )
    }
}
