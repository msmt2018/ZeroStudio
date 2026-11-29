package com.zerostudio.idea.settings.domain.repository

import com.zerostudio.idea.settings.domain.model.GitHubContributor
import com.zerostudio.idea.settings.domain.model.Translator

interface ContributorsRepository {

    fun getTranslators(): List<Translator>

    fun getGitHubContributors(): List<GitHubContributor>
}