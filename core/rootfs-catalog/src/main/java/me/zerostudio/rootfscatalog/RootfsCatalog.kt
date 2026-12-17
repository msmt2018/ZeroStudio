package me.zerostudio.rootfscatalog

import android.content.Context
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.util.zip.GZIPInputStream

/**
 * Shared Rootfs source catalogue used by Terminal and ChatAI Workspace.
 *
 * The compact bundled index stores [url, lastModified, size] tuples. Metadata
 * is derived from the canonical URL path, so the two product surfaces cannot
 * drift into separate hand-maintained release lists.
 */
data class RootfsCatalogEntry(
    val url: String,
    val name: String,
    val sourceId: String,
    val distribution: String,
    val release: String,
    val releaseLabel: String,
    val profile: String,
    val architecture: String,
    val build: String?,
    val format: String,
    val lastModified: String?,
    val size: String?,
) {
    val versionKey: String get() = "$distribution:$release:$profile:$architecture"
    val isRecommendedRelease: Boolean
        get() = distribution == "ubuntu" && profile == "minimal" && release == "noble" ||
            distribution == "ubuntu" && profile == "standard" && release == "noble" ||
            distribution == "debian" && release == "trixie" && (profile == "default" || profile == "cloud")
}

data class RootfsCatalogVersion(
    val key: String,
    val distribution: String,
    val release: String,
    val releaseLabel: String,
    val profile: String,
    val architecture: String,
    val builds: List<RootfsCatalogEntry>,
) {
    val latest: RootfsCatalogEntry get() = builds.first()
    val recommended: Boolean get() = latest.isRecommendedRelease
}

object RootfsCatalog {
    const val UBUNTU_WSL_STANDARD = "ubuntu-wsl-standard"
    const val UBUNTU_BASE_MINIMAL = "ubuntu-base-minimal"
    const val DEBIAN_LXC_DEFAULT = "debian-lxc-default"
    const val DEBIAN_LXC_CLOUD = "debian-lxc-cloud"

    data class Source(val id: String, val title: String, val description: String)

    val sources = listOf(
        Source(UBUNTU_WSL_STANDARD, "Ubuntu WSL · 标准版", "Canonical Ubuntu WSL Cloud Images"),
        Source(UBUNTU_BASE_MINIMAL, "Ubuntu Base · 最小版", "Canonical Ubuntu Base；安装后初始化 APT"),
        Source(DEBIAN_LXC_DEFAULT, "Debian LXC · Default 标准版", "Linux Containers Debian default Rootfs"),
        Source(DEBIAN_LXC_CLOUD, "Debian LXC · Cloud 版", "Linux Containers Debian cloud Rootfs"),
    )

    fun load(context: Context): List<RootfsCatalogEntry> {
        val json = context.applicationContext.assets.open("rootfs-archives.json.gz").use { input ->
            GZIPInputStream(input).use { gzip ->
                BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).readText()
            }
        }
        val root = org.json.JSONObject(json)
        val rows = root.getJSONArray("entries")
        return buildList(rows.length()) {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONArray(i)
                parse(row)?.let { add(it) }
            }
        }
    }

    /** All source URLs, including non-installable checksum and metadata files. */
    fun loadAllSourceUrls(context: Context): List<String> {
        val json = context.applicationContext.assets.open("rootfs-source-urls.json.gz").use { input ->
            GZIPInputStream(input).use { gzip ->
                BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).readText()
            }
        }
        val urls = org.json.JSONObject(json).getJSONArray("urls")
        return buildList(urls.length()) {
            for (i in 0 until urls.length()) {
                urls.optString(i).takeIf(String::isNotBlank)?.let(::add)
            }
        }
    }

    fun versions(
        entries: List<RootfsCatalogEntry>,
        sourceId: String,
        androidAbis: Array<String>,
    ): List<RootfsCatalogVersion> {
        val preferredArch = androidAbis.firstNotNullOfOrNull(::archiveArchitecture)
        return entries.asSequence()
            .filter { it.sourceId == sourceId }
            .groupBy { it.versionKey }
            .map { (key, builds) ->
                val ordered = builds.sortedWith(
                    compareByDescending<RootfsCatalogEntry> {
                        it.sourceId != UBUNTU_BASE_MINIMAL || it.release != "noble" ||
                            it.url.contains("/releases/noble/release/")
                    }.thenByDescending { artifactPreference(it) }
                        .thenByDescending { buildSortKey(it) }
                        .thenByDescending { it.url }
                )
                val first = ordered.first()
                RootfsCatalogVersion(
                    key, first.distribution, first.release, first.releaseLabel,
                    first.profile, first.architecture, ordered,
                )
            }
            .sortedWith(
                compareByDescending<RootfsCatalogVersion> { it.architecture == preferredArch }
                    .thenByDescending { it.recommended }
                    .thenByDescending { releaseSortKey(it.releaseLabel) }
            )
    }

    fun recommended(
        entries: List<RootfsCatalogEntry>,
        sourceId: String,
        androidAbis: Array<String>,
    ): RootfsCatalogEntry? {
        val arch = androidAbis.firstNotNullOfOrNull(::archiveArchitecture) ?: return null
        val candidates = entries.filter { it.sourceId == sourceId && it.architecture == arch }
        val preferred = when (sourceId) {
            UBUNTU_BASE_MINIMAL -> candidates.filter {
                it.distribution == "ubuntu" && it.release == "noble" && it.profile == "minimal" &&
                    (it.url.contains("/releases/noble/release/") || it.url.contains("/daily/current/"))
            }
            UBUNTU_WSL_STANDARD -> candidates.filter {
                it.distribution == "ubuntu" && it.release == "noble" && it.profile == "standard"
            }
            DEBIAN_LXC_DEFAULT -> candidates.filter {
                it.distribution == "debian" && it.release == "trixie" && it.profile == "default"
            }
            DEBIAN_LXC_CLOUD -> candidates.filter {
                it.distribution == "debian" && it.release == "trixie" && it.profile == "cloud"
            }
            else -> emptyList()
        }
        return preferred.sortedWith(
            compareByDescending<RootfsCatalogEntry> {
                sourceId != UBUNTU_BASE_MINIMAL || it.url.contains("/releases/noble/release/")
            }.thenByDescending { artifactPreference(it) }
                .thenByDescending { buildSortKey(it) }
        ).firstOrNull()
            ?: candidates.sortedWith(compareByDescending<RootfsCatalogEntry> { buildSortKey(it) }).firstOrNull()
    }

    fun archiveArchitecture(androidAbi: String): String? = when (androidAbi) {
        "arm64-v8a" -> "arm64"
        "armeabi-v7a" -> "armhf"
        "x86_64" -> "amd64"
        else -> null
    }

    private fun parse(row: JSONArray): RootfsCatalogEntry? {
        val url = row.optString(0).takeIf(String::isNotBlank) ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        val parts = path.split('/').filter(String::isNotBlank)
        val name = parts.lastOrNull() ?: return null
        val host = uri.host.orEmpty()
        val modified = row.optString(1).takeIf(String::isNotBlank)
        val size = row.optString(2).takeIf(String::isNotBlank)

        if (host == "cdimage.ubuntu.com" && "ubuntu-base" in parts && name.endsWith(".tar.gz")) {
            val base = parts.indexOf("ubuntu-base")
            val release = if (parts.getOrNull(base + 1) == "releases") parts.getOrNull(base + 2) else parts.getOrNull(base + 1)
            val arch = architectureFrom(name) ?: return null
            val buildStart = if (parts.getOrNull(base + 1) == "releases") base + 3 else base + 2
            val build = parts.drop(buildStart).dropLast(1).joinToString("/").takeIf { it.isNotBlank() }
            return RootfsCatalogEntry(url, name, UBUNTU_BASE_MINIMAL, "ubuntu",
                release.orEmpty(), releaseLabel(release.orEmpty()), "minimal", arch, build,
                "tar.gz", modified, size)
        }

        if (host == "cloud-images.ubuntu.com" && "wsl" in parts && name.endsWith(".rootfs.tar.gz")) {
            val i = parts.indexOf("wsl")
            val release = if (parts.getOrNull(i + 1) == "releases") parts.getOrNull(i + 2) else parts.getOrNull(i + 1)
            val arch = architectureFrom(name) ?: return null
            return RootfsCatalogEntry(url, name, UBUNTU_WSL_STANDARD, "ubuntu",
                release.orEmpty(), releaseLabel(release.orEmpty()), "standard", arch,
                parts.dropLast(1).lastOrNull(), "tar.gz", modified, size)
        }

        if (host == "images.linuxcontainers.org" && "debian" in parts && name == "rootfs.tar.xz") {
            val i = parts.indexOf("debian")
            val release = parts.getOrNull(i + 1) ?: return null
            val arch = parts.getOrNull(i + 2) ?: return null
            val profile = parts.getOrNull(i + 3) ?: return null
            if (profile != "default" && profile != "cloud") return null
            return RootfsCatalogEntry(url, name,
                if (profile == "default") DEBIAN_LXC_DEFAULT else DEBIAN_LXC_CLOUD,
                "debian", release, releaseLabel(release), profile, arch,
                parts.getOrNull(i + 4), "tar.xz", modified, size)
        }
        return null
    }

    private fun architectureFrom(value: String): String? =
        listOf("arm64", "armhf", "amd64", "i386", "ppc64el", "powerpc", "s390x", "riscv64", "loong64")
            .firstOrNull { Regex("(?<![a-z0-9])$it(?![a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(value) }

    private fun releaseLabel(release: String): String = when (release) {
        "bionic" -> "18.04 Bionic"
        "focal" -> "20.04 Focal"
        "jammy" -> "22.04 Jammy"
        "noble" -> "24.04 Noble"
        "resolute" -> "26.04 Resolute"
        "bookworm" -> "12 Bookworm"
        "trixie" -> "13 Trixie"
        "forky" -> "14 Forky"
        else -> release
    }

    private fun artifactPreference(entry: RootfsCatalogEntry): Int =
        if (entry.sourceId == UBUNTU_WSL_STANDARD && entry.name.contains("lts.rootfs.tar.gz")) 1 else 0

    private fun buildSortKey(entry: RootfsCatalogEntry): String {
        val build = entry.build.orEmpty()
        val buildDigits = build.replace(Regex("[^0-9]"), "")
        if (build.contains("current", ignoreCase = true)) {
            return "999999999999" + (entry.lastModified.orEmpty().replace(Regex("[^0-9]"), ""))
        }
        return buildDigits.takeIf { it.isNotBlank() }
            ?: entry.lastModified.orEmpty().replace(Regex("[^0-9]"), "")
    }

    private fun releaseSortKey(label: String): Int =
        Regex("^([0-9]+)").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
}
