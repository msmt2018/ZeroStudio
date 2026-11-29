package com.zerostudio.idea.crashreporter.domain.repository

import com.zerostudio.idea.crashreporter.domain.model.CrashReport
import kotlinx.coroutines.flow.Flow

interface CrashRepository {
    suspend fun addCrash(crash: CrashReport)
    suspend fun getLatestCrash(): CrashReport?
    fun getAllCrashes(): Flow<List<CrashReport>>
    suspend fun clearAllCrashes()
}
