package com.zerostudio.ai.agent.storage.android

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_run_snapshots WHERE runId = :runId LIMIT 1")
    suspend fun findSnapshot(runId: String): AgentRunSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSnapshot(snapshot: AgentRunSnapshotEntity)

    @Query(
        """
        UPDATE agent_run_snapshots
        SET sequence = :sequence,
            status = :status,
            updatedAtEpochMillis = :updatedAtEpochMillis,
            payload = :payload
        WHERE runId = :runId AND sequence = :expectedSequence
        """,
    )
    suspend fun replaceSnapshot(
        runId: String,
        expectedSequence: Long,
        sequence: Long,
        status: String,
        updatedAtEpochMillis: Long,
        payload: String,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: AgentRunEventEntity): Long

    @Query(
        """
        SELECT payload
        FROM agent_run_snapshots
        WHERE status NOT IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'LIMIT_REACHED')
        ORDER BY createdAtEpochMillis ASC, runId ASC
        """,
    )
    suspend fun unfinishedSnapshotPayloads(): List<String>

    @Query(
        """
        SELECT *
        FROM agent_run_events
        WHERE runId = :runId
        ORDER BY sequence ASC
        """,
    )
    fun observeEvents(runId: String): Flow<List<AgentRunEventEntity>>
}
