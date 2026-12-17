package me.zerostudio.rootfscatalog.catalog

import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.source.RootfsDistribution
import me.zerostudio.rootfscatalog.source.RootfsSourceProfile
import java.net.URI

/** Typed facade over the bundled URL index and source registry. */
class RootfsCatalog(
    private val entries: List<RootfsCatalogEntry>,
) {
    fun releases(sourceId: String): List<RootfsRelease> =
        entries.asSequence().filter { it.sourceId == sourceId }
            .groupBy { listOf(it.distribution, it.release, it.profile, it.architecture).joinToString(":") }
            .values.mapNotNull { rows ->
                val first = rows.first()
                val arch = RootfsArchitecture.fromArchive(first.architecture) ?: return@mapNotNull null
                val builds = rows.mapNotNull { row ->
                    val uri = runCatching { URI(row.url) }.getOrNull() ?: return@mapNotNull null
                    val format = row.format
                    val checksum = when (format) {
                        "tar.gz" -> uri.resolve("SHA256SUMS")
                        "tar.xz" -> uri.resolve("SHA256SUMS")
                        else -> null
                    }
                    RootfsBuild(row.url, uri, checksum, arch, format, row.build, row.size?.toLongOrNull(),
                        row.lastModified, row.url.contains("/release/"))
                }
                if (builds.isEmpty()) return@mapNotNull null
                RootfsRelease(
                    first.sourceId,
                    if (first.distribution == "debian") RootfsDistribution.DEBIAN else RootfsDistribution.UBUNTU,
                    first.release, first.releaseLabel, first.releaseLabel,
                    when (first.profile) {
                        "minimal" -> RootfsSourceProfile.BASE_MINIMAL
                        "standard" -> RootfsSourceProfile.WSL_STANDARD
                        "cloud" -> RootfsSourceProfile.LXC_CLOUD
                        else -> RootfsSourceProfile.LXC_DEFAULT
                    },
                    builds.sortedByDescending { it.buildId.orEmpty() },
                    first.isRecommendedRelease,
                )
            }.sortedWith(compareByDescending<RootfsRelease> { it.recommended }.thenByDescending { it.version })

    fun recommended(sourceId: String, supportedAbis: Array<String>): RootfsBuild? {
        val preferred = RootfsArchitecture.firstCompatible(supportedAbis) ?: return null
        return releases(sourceId).asSequence().filter { it.architecture == preferred }
            .flatMap { it.builds.asSequence() }
            .sortedWith(compareByDescending<RootfsBuild> { it.isStable }
                .thenByDescending { it.buildId.orEmpty() }
                .thenByDescending { it.lastModified.orEmpty() })
            .firstOrNull()
    }
}
