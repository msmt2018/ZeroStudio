package me.zerostudio.rootfscatalog

import android.content.Context
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import me.zerostudio.rootfscatalog.catalog.RootfsProviderRegistry
import me.zerostudio.rootfscatalog.source.RootfsSourceRegistry
import org.brotli.dec.BrotliInputStream
import org.json.JSONArray
import org.json.JSONObject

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
    val sizeBytes: Long? get() = size?.let(RootfsCatalog::parseHumanSizeBytes)
    val checksumUrl: String
        get() = url.substringBefore('?').substringBefore('#').substringBeforeLast('/') + "/SHA256SUMS"
    val isRecommendedRelease: Boolean
        get() = (distribution == "ubuntu" && profile == "minimal" && release == "noble") ||
            (distribution == "ubuntu" && profile == "standard" && release == "noble") ||
            (distribution == "debian" && release == "bookworm" && (profile == "default" || profile == "cloud"))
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

    val sources = RootfsSourceRegistry.defaults().map { source ->
        Source(source.id, source.title, "${source.baseUri.host} · ${source.profile.name}")
    }

    @Volatile private var cachedEntries: List<RootfsCatalogEntry>? = null

    fun load(context: Context, forceReload: Boolean = false): List<RootfsCatalogEntry> {
        if (!forceReload) cachedEntries?.let { return it }
        val json = readCompressedAsset(context, "rootfs-archives.bin")
        val rows = JSONObject(json).getJSONArray("entries")
        val registry = RootfsProviderRegistry()
        val parsed = buildList(rows.length()) {
            for (i in 0 until rows.length()) {
                parse(rows.getJSONArray(i), registry)?.let(::add)
            }
        }
        cachedEntries = parsed
        return parsed
    }

    fun loadAllSourceUrls(context: Context): List<String> {
        val json = readCompressedAsset(context, "rootfs-source-urls.bin")
        val urls = JSONObject(json).getJSONArray("urls")
        return buildList(urls.length()) {
            for (i in 0 until urls.length()) {
                urls.optString(i).takeIf(String::isNotBlank)?.let(::add)
            }
        }
    }

    /**
     * Groups entries by canonical versionKey and collapses symlink-mirrored
     * duplicates (same archive filename + lastModified + sizeBytes).
     */
    fun versions(
        entries: List<RootfsCatalogEntry>,
        sourceId: String,
        androidAbis: Array<String>,
    ): List<RootfsCatalogVersion> {
        val preferredArch = androidAbis.firstNotNullOfOrNull(::archiveArchitecture)
        return entries.asSequence()
            .filter { it.sourceId == sourceId }
            .groupBy { it.versionKey }
            .map { (key, rawBuilds) ->
                val deduplicated = rawBuilds
                    .sortedWith(
                        compareByDescending<RootfsCatalogEntry> { canonicalPathPreference(it) }
                            .thenByDescending { artifactPreference(it) }
                            .thenByDescending { buildSortKey(it) }
                            .thenByDescending { it.url },
                    )
                    .distinctBy { "${it.name}|${it.lastModified.orEmpty()}|${it.sizeBytes ?: -1L}|${it.build.orEmpty().takeIf { b -> it.distribution == "debian" }.orEmpty()}" }
                val first = deduplicated.first()
                RootfsCatalogVersion(
                    key, first.distribution, first.release, first.releaseLabel,
                    first.profile, first.architecture, deduplicated,
                )
            }
            .sortedWith(
                compareByDescending<RootfsCatalogVersion> { it.architecture == preferredArch }
                    .thenByDescending { it.recommended }
                    .thenByDescending { releaseSortKey(it.releaseLabel) },
            )
    }

    fun recommended(
        entries: List<RootfsCatalogEntry>,
        sourceId: String,
        androidAbis: Array<String>,
    ): RootfsCatalogEntry? {
        val arch = androidAbis.firstNotNullOfOrNull(::archiveArchitecture) ?: return null
        val candidates = entries.filter {
            it.sourceId == sourceId && it.architecture == arch &&
                (it.distribution != "debian" || it.release == "bookworm")
        }
        val preferred = when (sourceId) {
            UBUNTU_BASE_MINIMAL -> candidates.filter {
                it.distribution == "ubuntu" && it.release == "noble" && it.profile == "minimal" &&
                    (it.url.contains("/releases/noble/release/") || it.url.contains("/daily/current/"))
            }
            UBUNTU_WSL_STANDARD -> candidates.filter {
                it.distribution == "ubuntu" && it.release == "noble" && it.profile == "standard"
            }
            DEBIAN_LXC_DEFAULT -> candidates.filter {
                it.distribution == "debian" && it.release == "bookworm" && it.profile == "default"
            }
            DEBIAN_LXC_CLOUD -> candidates.filter {
                it.distribution == "debian" && it.release == "bookworm" && it.profile == "cloud"
            }
            else -> emptyList()
        }
        return preferred.sortedWith(
            compareByDescending<RootfsCatalogEntry> { canonicalPathPreference(it) }
                .thenByDescending { artifactPreference(it) }
                .thenByDescending { buildSortKey(it) },
        ).firstOrNull()
            ?: candidates.sortedWith(compareByDescending<RootfsCatalogEntry> { buildSortKey(it) }).firstOrNull()
    }

    fun archiveArchitecture(androidAbi: String): String? = when (androidAbi) {
        "arm64-v8a" -> "arm64"
        "armeabi-v7a" -> "armhf"
        "x86_64" -> "amd64"
        "x86" -> "i386"
        else -> null
    }

    /** Parses human strings from rootfs-archives.bin ("29M", "326M", "1.2G", "512K") or raw byte longs. */
    fun parseHumanSizeBytes(raw: String): Long? {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") return null
        text.toLongOrNull()?.let { return it }
        val match = Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*([KMGTP])?B?$", RegexOption.IGNORE_CASE).matchEntire(text)
            ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].uppercase()) {
            "K" -> 1024.0
            "M" -> 1024.0 * 1024.0
            "G" -> 1024.0 * 1024.0 * 1024.0
            "T" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            "P" -> 1024.0 * 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    private fun parse(row: JSONArray, registry: RootfsProviderRegistry): RootfsCatalogEntry? {
        val url = row.optString(0).takeIf { it.isNotBlank() } ?: return null
        val modified = row.optString(1).takeIf { it.isNotBlank() && it != "null" }
        val rawSize = row.optString(2).takeIf { it.isNotBlank() && it != "null" }
        val sizeBytes = rawSize?.let(::parseHumanSizeBytes)
        return registry.parse(url, modified, sizeBytes)
    }

    private fun canonicalPathPreference(entry: RootfsCatalogEntry): Int = when {
        entry.url.contains("/releases/${entry.release}/release/") -> 3
        entry.url.contains("/releases/${entry.release}/current/") -> 3
        entry.url.contains("/daily/current/") -> 2
        else -> 1
    }

    private fun artifactPreference(entry: RootfsCatalogEntry): Int = when {
        entry.sourceId == UBUNTU_WSL_STANDARD && entry.name.endsWith(".wsl", true) -> 2
        entry.sourceId == UBUNTU_WSL_STANDARD && entry.name.contains("lts.rootfs.tar.gz", true) -> 1
        else -> 0
    }

    private fun buildSortKey(entry: RootfsCatalogEntry): String {
        val decodedBuild = runCatching {
            URLDecoder.decode(entry.build.orEmpty(), Charsets.UTF_8.name())
        }.getOrDefault(entry.build.orEmpty())
        val digits = decodedBuild.replace(Regex("[^0-9]"), "")
        if (decodedBuild.contains("current", ignoreCase = true)) {
            return "999999999999" + entry.lastModified.orEmpty().replace(Regex("[^0-9]"), "")
        }
        return digits.takeIf { it.isNotBlank() }
            ?: entry.lastModified.orEmpty().replace(Regex("[^0-9]"), "")
    }

    private fun releaseSortKey(label: String): Int =
        Regex("^([0-9]+)").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun readCompressedAsset(context: Context, assetName: String): String {
        val bytes = context.applicationContext.assets.open(assetName).use { it.readBytes() }
        if (bytes.isEmpty()) return ""
        val decoders = buildList<(ByteArray) -> String> {
            if (bytes.size >= 18 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                add { payload ->
                    GZIPInputStream(ByteArrayInputStream(payload)).use {
                        BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
                    }
                }
                add(::readGzipDeflateIgnoringTrailer)
            }
            add { payload ->
                InflaterInputStream(ByteArrayInputStream(payload)).use {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
                }
            }
            add { payload ->
                InflaterInputStream(ByteArrayInputStream(payload), Inflater(true)).use {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
                }
            }
            add { payload ->
                BrotliInputStream(ByteArrayInputStream(payload)).use { brotli ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = brotli.read(buffer, 0, buffer.size)
                        if (count < 0) break
                        if (count > 0) output.write(buffer, 0, count)
                    }
                    output.toString(Charsets.UTF_8.name())
                }
            }
        }
        val expectedKey = when (assetName) {
            "rootfs-archives.bin" -> "entries"
            "rootfs-source-urls.bin" -> "urls"
            else -> throw IllegalArgumentException("Unknown Rootfs asset: $assetName")
        }
        var lastFailure: Exception? = null
        for (decode in decoders) {
            try {
                val decoded = decode(bytes)
                require(JSONObject(decoded).optJSONArray(expectedKey) != null)
                return decoded
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IllegalStateException("Unsupported or corrupt Rootfs asset: $assetName", lastFailure)
    }

    private fun readGzipDeflateIgnoringTrailer(bytes: ByteArray): String {
        val flags = bytes[3].toInt() and 0xff
        var offset = 10
        if (flags and 0x04 != 0) {
            val extraLen = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
            offset += 2 + extraLen
        }
        if (flags and 0x08 != 0) {
            while (offset < bytes.size - 8 && bytes[offset] != 0.toByte()) offset++
            offset++
        }
        if (flags and 0x10 != 0) {
            while (offset < bytes.size - 8 && bytes[offset] != 0.toByte()) offset++
            offset++
        }
        if (flags and 0x02 != 0) offset += 2
        val payloadLength = bytes.size - offset - 8
        require(payloadLength > 0) { "GZIP payload is empty" }
        return InflaterInputStream(ByteArrayInputStream(bytes, offset, payloadLength), Inflater(true)).use {
            BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
        }
    }
}