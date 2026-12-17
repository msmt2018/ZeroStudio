package me.zerostudio.rootfscatalog.catalog

import me.zerostudio.rootfscatalog.source.RootfsDistribution
import me.zerostudio.rootfscatalog.source.RootfsSourceProfile

data class RootfsRelease(
    val sourceId: String,
    val distribution: RootfsDistribution,
    val codename: String,
    val version: String,
    val displayName: String,
    val profile: RootfsSourceProfile,
    val builds: List<RootfsBuild>,
    val recommended: Boolean = false,
) {
    init {
        require(sourceId.isNotBlank())
        require(codename.isNotBlank())
        require(builds.isNotEmpty())
        require(builds.all { it.architecture == builds.first().architecture })
    }

    val architecture get() = builds.first().architecture
    val latestBuild get() = builds.maxWithOrNull(
        compareBy<RootfsBuild> { it.isStable }
            .thenBy { it.buildId.orEmpty() }
            .thenBy { it.lastModified.orEmpty() }
    )!!
}
