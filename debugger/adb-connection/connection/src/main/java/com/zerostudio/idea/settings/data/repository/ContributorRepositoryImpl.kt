package com.zerostudio.idea.settings.data.repository

import android.content.Context
import com.zerostudio.idea.settings.data.mapper.toGitHubContributor
import com.zerostudio.idea.settings.data.mapper.toTranslator
import com.zerostudio.idea.settings.data.parser.GitHubContributorParser
import com.zerostudio.idea.settings.data.parser.TranslatorParser
import com.zerostudio.idea.settings.domain.model.GitHubContributor
import com.zerostudio.idea.settings.domain.model.Translator
import com.zerostudio.idea.settings.domain.repository.ContributorsRepository

class ContributorsRepositoryImpl(
    private val context: Context
) : ContributorsRepository {

    override fun getTranslators(): List<Translator> {

        return TranslatorParser
            .loadJson(context)
            .sortedByDescending { it.translated }
            .map { it.toTranslator() }
    }

    override fun getGitHubContributors(): List<GitHubContributor> {

        return GitHubContributorParser
            .loadJson(context)
            .sortedByDescending { it.contributions }
            .map { it.toGitHubContributor() }
    }
}