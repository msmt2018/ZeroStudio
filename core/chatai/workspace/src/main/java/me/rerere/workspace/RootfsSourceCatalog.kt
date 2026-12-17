package me.rerere.workspace

import android.content.Context
import me.zerostudio.rootfscatalog.RootfsCatalog as SharedRootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalogEntry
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
    private val catalogSourceId: String? = null,
    private val catalogArchitecture: String? = null,
    private val catalogRecommended: Boolean? = null,
    private val catalogReleaseLabel: String? = null,
) {
    val sourceId: String get() = catalogSourceId ?: when {
        id.contains("wsl") -> "ubuntu-wsl-standard"
        id.contains("base") || id.contains("daily") || id.contains("snapshot") -> "ubuntu-base-minimal"
        id.contains("debian") && id.contains("cloud") -> "debian-lxc-cloud"
        id.contains("debian") -> "debian-lxc-default"
        else -> "other"
    }
    val architecture: String get() = catalogArchitecture ?: Regex("(arm64|armhf|amd64|i386|ppc64el|s390x|riscv64)", RegexOption.IGNORE_CASE)
        .find(url)?.value?.lowercase() ?: "unknown"
    val recommended: Boolean get() = catalogRecommended ?: (id == "ubuntu-24.04-base-arm64" || id == "ubuntu-24.04-wsl-arm64" || id == "debian-13-trixie-default-arm64")
    val releaseLabel: String get() = catalogReleaseLabel ?: title.substringBefore(" · ")
}

data class RootfsSourceGroup(
    val id: String,
    val title: String,
    val description: String,
)

object RootfsSourceCatalog {
    const val DEFAULT_SOURCE_ID = "ubuntu-24.04-wsl-arm64"

    /** Load all installable archives from the APK's shared source index. */
    fun load(context: Context): List<RootfsSourcePreset> =
        fromCatalogEntries(SharedRootfsCatalog.load(context))

    /** Versions are ordered by the shared provider's release/build policy. */
    fun versions(
        context: Context,
        sourceId: String,
        supportedAbis: Array<String>,
    ): List<RootfsSourcePreset> {
        val entries = SharedRootfsCatalog.load(context)
        return SharedRootfsCatalog.versions(entries, sourceId, supportedAbis)
            .flatMap { version -> fromCatalogEntries(version.builds) }
    }

    /** Uses the same stable/recommended build selection as Terminal's shared catalogue. */
    fun recommended(
        context: Context,
        sourceId: String,
        supportedAbis: Array<String>,
    ): RootfsSourcePreset? {
        val entries = SharedRootfsCatalog.load(context)
        val selected = SharedRootfsCatalog.recommended(entries, sourceId, supportedAbis) ?: return null
        return fromCatalogEntries(listOf(selected)).firstOrNull()
    }

    /** Pure mapping kept separately so catalogue integration is unit-testable. */
    fun fromCatalogEntries(entries: List<RootfsCatalogEntry>): List<RootfsSourcePreset> =
        entries.map { entry ->
            val profileLabel = when (entry.profile) {
                "minimal" -> "Base 最小版"
                "standard" -> "WSL 标准版"
                "cloud" -> "LXC Cloud"
                else -> "LXC Default"
            }
            val archiveName = runCatching { URI(entry.url).path.substringAfterLast('/') }
                .getOrDefault(entry.name)
            val stableId = listOf(
                entry.sourceId, entry.release, entry.profile, entry.architecture,
                entry.build.orEmpty(), archiveName,
            ).filter(String::isNotBlank).joinToString("-")
                .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            RootfsSourcePreset(
                id = stableId,
                title = entry.releaseLabel + " · " + profileLabel + " · " + entry.architecture.uppercase(),
                description = entry.distribution.uppercase() + " " + entry.profile + " archive",
                url = entry.url,
                catalogSourceId = entry.sourceId,
                catalogArchitecture = entry.architecture,
                catalogRecommended = entry.isRecommendedRelease,
                catalogReleaseLabel = entry.releaseLabel,
            )
        }.distinctBy(RootfsSourcePreset::url)
            .sortedWith(compareByDescending<RootfsSourcePreset> { it.recommended }
                .thenBy { it.sourceId }
                .thenByDescending { it.releaseLabel }
                .thenBy { it.id })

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
        RootfsSourcePreset(
            id = "debian-14-forky-default-arm64",
            title = "Debian 14 Forky · LXC Default · ARM64",
            description = "Linux Containers 标准 default Rootfs；开发版。",
            url = "https://images.linuxcontainers.org/images/debian/forky/arm64/default/20261213_05%3A24/rootfs.tar.xz",
        ),
        RootfsSourcePreset(
            id = "debian-14-forky-cloud-arm64",
            title = "Debian 14 Forky · LXC Cloud · ARM64",
            description = "Linux Containers cloud Rootfs；开发版。",
            url = "https://images.linuxcontainers.org/images/debian/forky/arm64/cloud/20261213_05%3A24/rootfs.tar.xz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-20.04-base-arm64",
            title = "Ubuntu 20.04 LTS · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；旧 LTS，安装后执行 APT Bootstrap。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/20.04/release/ubuntu-base-20.04.5-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-18.04-base-arm64",
            title = "Ubuntu 18.04 LTS · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；旧 LTS，安装后执行 APT Bootstrap。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/18.04/release/ubuntu-base-18.04.5-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-16.04-base-arm64",
            title = "Ubuntu 16.04 · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；已结束标准支持。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/16.04/release/ubuntu-base-16.04.6-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-14.04-base-arm64",
            title = "Ubuntu 14.04 · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；已结束标准支持。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/14.04.6/release/ubuntu-base-14.04.6-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-25.10-base-arm64",
            title = "Ubuntu 25.10 · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；非 LTS。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/25.10/release/ubuntu-base-25.10-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.04-base-arm64",
            title = "Ubuntu 26.04 · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base；开发/预发布来源。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.10-beta-base-arm64",
            title = "Ubuntu 26.10 Beta · Base 最小版 · ARM64",
            description = "Canonical Ubuntu Base Beta 镜像。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.10/beta/ubuntu-base-26.10-beta-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.10-snapshot-1-arm64",
            title = "Ubuntu 26.10 Snapshot 1 · ARM64",
            description = "Canonical Ubuntu Base snapshot。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.10/release/snapshot-1/ubuntu-base-26.10-snapshot1-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.10-snapshot-2-arm64",
            title = "Ubuntu 26.10 Snapshot 2 · ARM64",
            description = "Canonical Ubuntu Base snapshot。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.10/release/snapshot-2/ubuntu-base-26.10-snapshot2-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.10-snapshot-3-arm64",
            title = "Ubuntu 26.10 Snapshot 3 · ARM64",
            description = "Canonical Ubuntu Base snapshot。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.10/release/snapshot-3/ubuntu-base-26.10-snapshot3-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-26.10-snapshot-4-arm64",
            title = "Ubuntu 26.10 Snapshot 4 · ARM64",
            description = "Canonical Ubuntu Base snapshot。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.10/release/snapshot-4/ubuntu-base-26.10-snapshot4-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-27.04-snapshot-1-arm64",
            title = "Ubuntu 27.04 Snapshot 1 · ARM64",
            description = "Canonical Ubuntu Base snapshot。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/releases/27.04/release/snapshot-1/ubuntu-base-27.04-snapshot1-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-bionic-daily-arm64",
            title = "Ubuntu Bionic Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current；旧发行版。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/bionic/daily/current/bionic-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-focal-daily-arm64",
            title = "Ubuntu Focal Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current；旧 LTS。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/focal/daily/current/focal-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-jammy-daily-arm64",
            title = "Ubuntu Jammy Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/jammy/daily/current/jammy-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-noble-daily-arm64",
            title = "Ubuntu Noble Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-resolute-daily-arm64",
            title = "Ubuntu Resolute Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/resolute/daily/current/resolute-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-stonking-daily-arm64",
            title = "Ubuntu Stonking Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/stonking/daily/current/stonking-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-tenacious-daily-arm64",
            title = "Ubuntu Tenacious Daily · Base 最小版 · ARM64",
            description = "Ubuntu Base daily/current。",
            url = "https://cdimage.ubuntu.com/ubuntu-base/tenacious/daily/current/tenacious-base-arm64.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-kinetic-wsl-arm64",
            title = "Ubuntu Kinetic · WSL 标准版 · ARM64",
            description = "Ubuntu WSL Cloud Image；已结束支持。",
            url = "https://cloud-images.ubuntu.com/wsl/kinetic/current/ubuntu-kinetic-wsl-arm64-wsl.rootfs.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-lunar-wsl-arm64",
            title = "Ubuntu Lunar · WSL 标准版 · ARM64",
            description = "Ubuntu WSL Cloud Image；已结束支持。",
            url = "https://cloud-images.ubuntu.com/wsl/lunar/current/ubuntu-lunar-wsl-arm64-wsl.rootfs.tar.gz",
        ),
        RootfsSourcePreset(
            id = "ubuntu-mantic-wsl-arm64",
            title = "Ubuntu Mantic · WSL 标准版 · ARM64",
            description = "Ubuntu WSL Cloud Image；已结束支持。",
            url = "https://cloud-images.ubuntu.com/wsl/mantic/current/ubuntu-mantic-wsl-arm64-wsl.rootfs.tar.gz",
        ),
    )

    val sources: List<RootfsSourceGroup> = listOf(
        RootfsSourceGroup("ubuntu-wsl-standard", "Ubuntu WSL · 标准版", "Canonical Ubuntu WSL Cloud Images"),
        RootfsSourceGroup("ubuntu-base-minimal", "Ubuntu Base · 最小版", "Canonical Ubuntu Base；安装后自动初始化 APT 与开发基础包"),
        RootfsSourceGroup("debian-lxc-default", "Debian LXC · Default 标准版", "Linux Containers Debian default Rootfs"),
        RootfsSourceGroup("debian-lxc-cloud", "Debian LXC · Cloud 版", "Linux Containers Debian cloud Rootfs"),
    )

    val default: RootfsSourcePreset
        get() = presets.first { it.id == DEFAULT_SOURCE_ID }

    fun find(id: String): RootfsSourcePreset? = presets.firstOrNull { it.id == id }
    fun findSource(id: String): RootfsSourceGroup? = sources.firstOrNull { it.id == id }
    fun versions(sourceId: String): List<RootfsSourcePreset> = presets
        .filter { it.sourceId == sourceId }
        .sortedWith(compareByDescending<RootfsSourcePreset> { it.recommended }.thenByDescending { it.releaseLabel })
    fun recommended(sourceId: String, supportedAbis: Array<String>): RootfsSourcePreset? {
        val deviceArch = supportedAbis.firstNotNullOfOrNull { abi ->
            when (abi) { "arm64-v8a" -> "arm64"; "armeabi-v7a" -> "armhf"; "x86_64" -> "amd64"; else -> null }
        } ?: return null
        return versions(sourceId).firstOrNull { it.architecture == deviceArch && it.recommended }
            ?: versions(sourceId).firstOrNull { it.architecture == deviceArch }
    }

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
        require(uri.port == -1 || uri.port == 443) {
            "Rootfs URL must use the standard HTTPS port"
        }
        require(uri.fragment == null) {
            "Rootfs URL must not contain a fragment"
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
