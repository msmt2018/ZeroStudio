package com.zerostudio.idea.core.data.remote.mapper

import com.zerostudio.idea.adb.connection.BuildConfig
import com.zerostudio.idea.core.data.remote.dto.GithubReleaseDto
import com.zerostudio.idea.core.domain.model.GithubRelease
import com.zerostudio.idea.core.domain.model.GithubReleaseType

fun GithubReleaseDto.toDomain(releaseType: Int): GithubRelease {
    val flavor = if (releaseType == GithubReleaseType.STABLE_FDROID) {
        BuildConfig.DIST_FLAVOR_FDROID
    } else {
        BuildConfig.DIST_FLAVOR_GITHUB
    }
    val apkAsset = assets.firstOrNull {
        it.name.contains(flavor, ignoreCase = true) && it.name.endsWith(".apk")
    }

    return GithubRelease(
        tagName = tagName,
        apkUrl = apkAsset?.browserDownloadUrl,
        body = body
    )
}
