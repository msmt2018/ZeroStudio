package com.zerostudio.idea.core.data.remote.mapper

import com.zerostudio.idea.core.data.remote.dto.GithubReleaseDto
import com.zerostudio.idea.core.data.remote.dto.GithubRepoStatsDto
import com.zerostudio.idea.core.domain.model.GithubRepoStats

fun mapToRepoStats(
    repoInfo: GithubRepoStatsDto,
    releases: List<GithubReleaseDto>
): GithubRepoStats {
    val totalDownloads = releases
        .flatMap { it.assets }
        .sumOf { it.downloadCount }

    val latestRelease = releases.firstOrNull()

    return GithubRepoStats(
        stars = repoInfo.stars,
        forks = repoInfo.forks,
        openIssues = repoInfo.openIssues,
        totalDownloadCount = totalDownloads,
        license = repoInfo.license?.spdxId
            ?.takeIf { it != "NOASSERTION" }
            ?: repoInfo.license?.name
            ?: "No licenses",
        latestVersion = latestRelease?.tagName ?: "N/A"
    )
}