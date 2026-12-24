package me.zerostudio.rootfscatalog

import android.content.Context
import org.brotli.dec.BrotliInputStream
import org.json.JSONArray
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStreamReader
import java.net.URI
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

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
            distribution == "debian" && release == "bookworm" && (profile == "default" || profile == "cloud")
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

    val sources = me.zerostudio.rootfscatalog.source.RootfsSourceRegistry.defaults()
        .map { source ->
            Source(source.id, source.title, "${source.baseUri.host} · ${source.profile.name}")
        }

    fun load(context: Context): List<RootfsCatalogEntry> {
        val json = readCompressedAsset(context, "rootfs-archives.bin")
        val root = org.json.JSONObject(json)
        val rows = root.getJSONArray("entries")
        return buildList(rows.length()) {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONArray(i)
                parse(row)?.let { add(it) }
            }
        }
    }

    /**
     * Reads the bundled JSON index. Gzip is the canonical format; raw DEFLATE
     * is accepted for the legacy source-url blob whose historical asset was
     * published without the gzip wrapper. The asset extension is deliberately
     * not ".gz" so Android's asset merger does not reinterpret the payload.
     */
    private fun readCompressedAsset(context: Context, assetName: String): String {
        val bytes = context.applicationContext.assets.open(assetName).use { it.readBytes() }
        if (bytes.isEmpty()) return ""

        val decoders = buildList<(ByteArray) -> String> {
            if (isGzip(bytes)) {
                add { payload ->
                    GZIPInputStream(ByteArrayInputStream(payload)).use { gzip ->
                        BufferedReader(InputStreamReader(gzip, Charsets.UTF_8)).readText()
                    }
                }
                add(::readGzipDeflateIgnoringTrailer)
            }
            add { payload ->
                InflaterInputStream(ByteArrayInputStream(payload)).use { inflater ->
                    BufferedReader(InputStreamReader(inflater, Charsets.UTF_8)).readText()
                }
            }
            add { payload ->
                InflaterInputStream(ByteArrayInputStream(payload), Inflater(true)).use { inflater ->
                    BufferedReader(InputStreamReader(inflater, Charsets.UTF_8)).readText()
                }
            }
            add { payload ->
                val brotli = BrotliInputStream(ByteArrayInputStream(payload))
                object : FilterInputStream(brotli) {
                    private val singleByte = ByteArray(1)

                    /**
                     * org.brotli:dec:0.1.2 has inconsistent single-byte and bulk
                     * read buffering. Route every caller through a one-byte bulk
                     * read so large reads cannot lose buffered output and the
                     * single-byte API cannot report an empty stream prematurely.
                     */
                    override fun read(): Int {
                        val count = super.read(singleByte, 0, 1)
                        return if (count < 0) -1 else singleByte[0].toInt() and 0xff
                    }

                    override fun read(target: ByteArray, offset: Int, length: Int): Int {
                        if (offset < 0 || length < 0 || length > target.size - offset) {
                            throw IndexOutOfBoundsException()
                        }
                        if (length == 0) return 0

                        val first = read()
                        if (first < 0) return -1
                        target[offset] = first.toByte()
                        var count = 1
                        while (count < length) {
                            val next = read()
                            if (next < 0) break
                            target[offset + count] = next.toByte()
                            count++
                        }
                        return count
                    }
                }.use { safeBrotli ->
                    BufferedReader(InputStreamReader(safeBrotli, Charsets.UTF_8)).readText()
                }
            }
        }

        val expectedRootKey = when (assetName) {
            "rootfs-archives.bin" -> "entries"
            "rootfs-source-urls.bin" -> "urls"
            else -> throw IllegalArgumentException("Unknown Rootfs asset: $assetName")
        }

        var lastFailure: Exception? = null
        for (decode in decoders) {
            try {
                val decoded = decode(bytes)
                // A decompressor can sometimes accept bytes from another format and
                // return garbage without throwing. Validate the expected JSON schema
                // before accepting a decoder so the Brotli fallback is still reached.
                val root = org.json.JSONObject(decoded)
                require(root.optJSONArray(expectedRootKey) != null) {
                    "Decoded Rootfs asset does not contain '$expectedRootKey'"
                }
                return decoded
            } catch (failure: Exception) {
                lastFailure = failure
            }
        }
        throw IllegalStateException("Unsupported or corrupt Rootfs asset: $assetName", lastFailure)
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 18 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()

    /**
     * Android's asset merger validates and expands .gz files before packaging.
     * The checked-in legacy index has a valid DEFLATE body but an invalid GZIP
     * trailer, so keep it as .bin and decode its body without trusting the
     * stale CRC/size trailer. Optional GZIP header fields are skipped correctly.
     */
    private fun readGzipDeflateIgnoringTrailer(bytes: ByteArray): String {
        require(isGzip(bytes)) { "Invalid GZIP header" }
        val flags = bytes[3].toInt() and 0xff
        var offset = 10

        if (flags and 0x04 != 0) {
            require(offset + 2 <= bytes.size - 8) { "Truncated GZIP extra field" }
            val extraLength = (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8)
            offset += 2 + extraLength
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

        require(offset < bytes.size - 8) { "GZIP payload is empty or truncated" }
        val payloadLength = bytes.size - offset - 8
        require(payloadLength > 0) { "GZIP payload is empty" }
        InflaterInputStream(
            ByteArrayInputStream(bytes, offset, payloadLength),
            Inflater(true),
        ).use { inflater ->
            return BufferedReader(InputStreamReader(inflater, Charsets.UTF_8)).readText()
        }
    }

    /** All source URLs, including non-installable checksum and metadata files. */
    fun loadAllSourceUrls(context: Context): List<String> {
        val json = readCompressedAsset(context, "rootfs-source-urls.bin")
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
            .filter { it.distribution != "debian" || it.release == "bookworm" }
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
        val url = row.optString(0).takeIf { it.isNotBlank() } ?: return null
        val modified = row.optString(1).takeIf { it.isNotBlank() }
        val size = row.optString(2).takeIf { it.isNotBlank() }?.toLongOrNull()
        return me.zerostudio.rootfscatalog.catalog.RootfsProviderRegistry()
            .parse(url, modified, size)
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
