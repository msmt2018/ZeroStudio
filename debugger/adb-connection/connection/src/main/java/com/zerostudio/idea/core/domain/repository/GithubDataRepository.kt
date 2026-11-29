package com.zerostudio.idea.core.domain.repository

import com.zerostudio.idea.core.domain.model.GithubRepoStats
import com.zerostudio.idea.settings.domain.model.UpdateResult
import kotlinx.coroutines.flow.Flow

interface GithubDataRepository {
    suspend fun fetchLatestRelease(includePrerelease: Boolean, releaseType: Int): UpdateResult
    fun observeRepoStats(): Flow<GithubRepoStats>
    suspend fun refreshRepoStats()
}