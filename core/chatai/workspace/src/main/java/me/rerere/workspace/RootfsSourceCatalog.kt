package me.rerere.workspace

import java.net.URI

/**
 * Canonical, directly downloadable Rootfs archives.
 *
 * The catalogue intentionally distinguishes standard userlands from minimal
 * base images. Historical/date-stamped mirrors remain importable through the
 * custom URL option; these presets point at stable current/release locations.
 */
data class RootfsSourcePreset(
    val id: String,
    val title: String,
    val description: String,
    val url: String,
)

object RootfsSourceCatalog {
    const val DEFAULT_SOURCE_ID = "ubuntu-24.04-wsl-arm64"

    val presets: List<RootfsSourcePreset> = listOf(
        RootfsSourcePreset(
            id = DEFAULT_SOURCE_ID,
            title = "Ubuntu 24.04 LTS · 标准版 · ARM64",
            description = "Canonical Ubuntu WSL Cloud Image；默认推荐，包含常用标准用户态工具。",
            url = "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-22.04-wsl-arm64",
            title = "Ubuntu 22.04 LTS · 标准版 · ARM64",
            description = "Canonical Ubuntu WSL Cloud Image。",
            url = "https://cloud-images.ubuntu.com/wsl/releases/jammy/current/ubuntu-jammy-wsl-arm64-wsl.rootfs.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-24.04-base-arm64",
            title = "Ubuntu 24.04 LTS · 最小版 · ARM64",
            description = "Canonical Ubuntu Base；安装后执行 APT Bootstrap。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-22.04-base-arm64",
            title = "Ubuntu 22.04 LTS · 最小版 · ARM64",
            description = "Canonical Ubuntu Base；安装后执行 APT Bootstrap。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/jammy/release/ubuntu-base-22.04.5-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "debian-13-trixie-default-arm64",
            title = "Debian 13 Trixie · LXC Default · ARM64",
            description = "Linux Containers 标准 default Rootfs。",
            url = "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/20261213_05%3A24/rootfs.tar.xz",
        ),
        RootfsSourcePreset(
            id = "debian-12-bookworm-default-arm64",
            title = "Debian 12 Bookworm · LXC Default · ARM64",
            description = "Linux Containers 标准 default Rootfs。",
            url = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261213_05%3A24/rootfs.tar.xz",
        ),
        RootfsSourcePreset(
            id = "debian-13-trixie-cloud-arm64",
            title = "Debian 13 Trixie · LXC Cloud · ARM64",
            description = "Linux Containers cloud Rootfs；偏向云环境。",
            url = "https://images.linuxcontainers.org/images/debian/trixie/arm64/cloud/20261213_05%3A24/rootfs.tar.xz",
        ),
        RootfsSourcePreset(
            id = "debian-12-bookworm-cloud-arm64",
            title = "Debian 12 Bookworm · LXC Cloud · ARM64",
            description = "Linux Containers cloud Rootfs；偏向云环境。",
            url = "https://images.linuxcontainers.org/images/debian/bookworm/arm64/cloud/20261213_05%3A24/rootfs.tar.xz",
        ),
    )

    val default: RootfsSourcePreset
        get() = presets.first { it.id == DEFAULT_SOURCE_ID }

    fun find(id: String): RootfsSourcePreset? = presets.firstOrNull { it.id == id }

    /**
     * Accept direct HTTPS tar archives only. Disk images, squashfs images,
     * metadata documents and ordinary HTML pages are not Rootfs tar archives.
     */
    fun validateArchiveUrl(rawUrl: String): String {
        val value = rawUrl.trim()
        require(value.isNotEmpty()) { "Rootfs URL is required" }
        val uri = runCatching { URI(value) }
            .getOrElse { throw IllegalArgumentException("Invalid Rootfs URL", it) }
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "Rootfs URL must use HTTPS"
        }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Rootfs URL must contain a valid host and must not contain credentials"
        }
        val path = uri.path.orEmpty().lowercase()
        require(
            path.endsWith(".tar.gz") ||
                path.endsWith(".tar.xz") ||
                path.endsWith(".tgz") ||
                path.endsWith(".txz") ||
                path.endsWith(".wsl")
        ) {
            "Only direct .tar.gz, .tar.xz, .tgz, .txz or .wsl Rootfs archives are supported"
        }
        return value
    }
}
