package com.zerostudio.idea.settings.data.mapper

import com.zerostudio.idea.settings.data.dto.GitHubContributorDto
import com.zerostudio.idea.settings.domain.model.GitHubContributor

fun GitHubContributorDto.toGitHubContributor(): GitHubContributor {
    return GitHubContributor(
        name = name,
        username = username,
        profileUrl = profileUrl,
        avatarAssetPath = avatar,
        contributions = contributions
    )
}
