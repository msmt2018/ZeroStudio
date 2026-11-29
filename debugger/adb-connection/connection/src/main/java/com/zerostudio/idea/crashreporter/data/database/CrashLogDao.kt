package com.zerostudio.idea.crashreporter.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomWarnings
import com.zerostudio.idea.crashreporter.data.model.CrashLogEntity
import com.zerostudio.idea.crashreporter.domain.model.CrashReport
import kotlinx.coroutines.flow.Flow

@Dao
interface CrashLogDao {
    @Insert
    suspend fun insertCrash(crash: CrashLogEntity)

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT * FROM crash_logs ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestCrash(): CrashReport?

    @Query("SELECT * FROM crash_logs ORDER BY timestamp DESC")
    fun getAllCrashes(): Flow<List<CrashLogEntity>>

    @Query("DELETE FROM crash_logs")
    suspend fun clearAllCrashes()
}
