package me.zerostudio.rootfscatalog.catalog

import java.net.URI
import java.security.MessageDigest

/**
 * Resolves an installable archive URL into the stable identity and metadata
 * consumed by Terminal Runtime. The URL must also exist in the bundled source
 * catalogue before onboarding can select it.
 */
data class RootfsArchiveDescriptor(
    val rootfsId: String,
    val distribution: String,
    val release: String,
    val architecture: String,
    val profile: String,
    val archiveFileName: String,
    val localArchiveFileName: String,
    val archiveUrl: String,
    val checksumUrl: String,
    val format: String,
)

object RootfsArchiveResolver {
    /**
     * Resolves a SHA-256 entry from a standard GNU/BSD-style checksum manifest.
     * Only an exact archive basename match is accepted; a digest for another
     * archive in the same directory must never be reused.
     */
    fun resolveSha256(manifest: String, archiveFileName: String): String? {
        if (archiveFileName.isBlank()) return null
        return manifest.lineSequence()
            .mapNotNull { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) return@mapNotNull null
                val parts = line.split(Regex("\\s+"), limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val listedName = parts[1].trim().removePrefix("*").substringAfterLast('/')
                val digest = parts[0].trim()
                digest.takeIf {
                    listedName == archiveFileName &&
                        it.matches(Regex("[a-fA-F0-9]{64}"))
                }
            }
            .firstOrNull()
    }

    private val architecturePattern =
        Regex("(?i)(?:^|[^a-z0-9])(arm64|armhf|amd64|i386|riscv64|loong64|ppc64el|powerpc|s390x)(?:[^a-z0-9]|$)")

    fun resolve(url: String, supportedAndroidAbis: Array<String>): RootfsArchiveDescriptor? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        if (uri.port !in setOf(-1, 443)) return null

        val path = uri.path.orEmpty()
        val parts = path.split('/').filter(String::isNotBlank)
        val fileName = parts.lastOrNull() ?: return null
        val host = uri.host.lowercase()
        val androidArchitecture = RootfsArchitecture.firstCompatible(supportedAndroidAbis) ?: return null

        val archiveArchitecture = when {
            host == "images.linuxcontainers.org" -> {
                val index = parts.indexOf("debian")
                parts.getOrNull(index + 2)
            }
            else -> architecturePattern.find(fileName)?.groupValues?.getOrNull(1)?.lowercase()
        } ?: return null
        if (!archiveArchitecture.equals(androidArchitecture.archiveName, true)) return null

        val distribution: String
        val release: String
        val profile: String
        val format: String
        when {
            host == "cdimage.ubuntu.com" &&
                "ubuntu-base" in parts &&
                (fileName.endsWith(".tar.gz") || fileName.endsWith(".tgz")) -> {
                val index = parts.indexOf("ubuntu-base")
                release = if (parts.getOrNull(index + 1) == "releases") {
                    parts.getOrNull(index + 2)
                } else {
                    parts.getOrNull(index + 1)
                } ?: return null
                distribution = "ubuntu"
                profile = "minimal"
                format = "tar.gz"
            }
            host == "cloud-images.ubuntu.com" &&
                "wsl" in parts &&
                fileName.endsWith(".rootfs.tar.gz") -> {
                val index = parts.indexOf("wsl")
                release = if (parts.getOrNull(index + 1) == "releases") {
                    parts.getOrNull(index + 2)
                } else {
                    parts.getOrNull(index + 1)
                } ?: return null
                distribution = "ubuntu"
                profile = "standard"
                format = "tar.gz"
            }
            host == "images.linuxcontainers.org" &&
                "debian" in parts &&
                fileName == "rootfs.tar.xz" -> {
                val index = parts.indexOf("debian")
                release = parts.getOrNull(index + 1) ?: return null
                profile = parts.getOrNull(index + 3)
                    ?.takeIf { it == "default" || it == "cloud" } ?: return null
                distribution = "debian"
                format = "tar.xz"
            }
            else -> return null
        }

        val canonicalUrl = uri.toASCIIString()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonicalUrl.toByteArray(Charsets.UTF_8))
            .take(6)
            .joinToString("") { "%02x".format(it) }
        val rootfsId = "$distribution-$release-$profile-${androidArchitecture.archiveName}-$digest"
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
        val directory = canonicalUrl.substringBefore('?').substringBefore('#').substringBeforeLast('/')
        return RootfsArchiveDescriptor(
            rootfsId = rootfsId,
            distribution = distribution,
            release = release,
            architecture = androidArchitecture.archiveName,
            profile = profile,
            archiveFileName = fileName,
            localArchiveFileName = "$rootfsId.$format",
            archiveUrl = canonicalUrl,
            checksumUrl = "$directory/SHA256SUMS",
            format = format,
        )
    }
}
