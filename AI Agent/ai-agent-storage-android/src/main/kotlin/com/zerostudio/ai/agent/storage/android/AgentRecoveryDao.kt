package com.zerostudio.ai.agent.storage.android

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AgentRecoveryDao {
    @Query("SELECT * FROM agent_recovery_checkpoints WHERE runId = :runId LIMIT 1")
    suspend fun findCheckpoint(runId: String): AgentRecoveryCheckpointEntity?

    @Query("SELECT payload FROM agent_recovery_checkpoints ORDER BY updatedAtEpochMillis ASC, runId ASC")
    suspend fun allCheckpointPayloads(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCheckpoint(entity: AgentRecoveryCheckpointEntity): Long

    @Query(
        """
        UPDATE agent_recovery_checkpoints
        SET checkpointVersion = :checkpointVersion,
            updatedAtEpochMillis = :updatedAtEpochMillis,
            payload = :payload
        WHERE runId = :runId AND checkpointVersion = :expectedVersion
        """,
    )
    suspend fun replaceCheckpoint(
        runId: String,
        expectedVersion: Long,
        checkpointVersion: Long,
        updatedAtEpochMillis: Long,
        payload: String,
    ): Int

    @Query(
        """
        SELECT * FROM agent_tool_invocation_ledger
        WHERE runId = :runId AND invocationId = :invocationId
        LIMIT 1
        """,
    )
    suspend fun findInvocation(runId: String, invocationId: String): AgentToolInvocationEntity?

    @Query(
        """
        SELECT payload FROM agent_tool_invocation_ledger
        WHERE runId = :runId
        ORDER BY invocationId ASC
        """,
    )
    suspend fun invocationPayloads(runId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertInvocation(entity: AgentToolInvocationEntity): Long

    @Query(
        """
        UPDATE agent_tool_invocation_ledger
        SET state = :updatedState,
            updatedAtEpochMillis = :updatedAtEpochMillis,
            payload = :payload
        WHERE runId = :runId
          AND invocationId = :invocationId
          AND state = :expectedState
        """,
    )
    suspend fun replaceInvocation(
        runId: String,
        invocationId: String,
        expectedState: String,
        updatedState: String,
        updatedAtEpochMillis: Long,
        payload: String,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLease(entity: AgentRecoveryLeaseEntity): Long

    @Query(
        """
        UPDATE agent_recovery_leases
        SET ownerId = :ownerId, leaseUntilEpochMillis = :leaseUntilEpochMillis
        WHERE runId = :runId AND leaseUntilEpochMillis <= :nowEpochMillis
        """,
    )
    suspend fun replaceExpiredLease(
        runId: String,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Int

    @Query(
        """
        UPDATE agent_recovery_leases
        SET leaseUntilEpochMillis = :leaseUntilEpochMillis
        WHERE runId = :runId
          AND ownerId = :ownerId
          AND leaseUntilEpochMillis > :nowEpochMillis
        """,
    )
    suspend fun renewLease(
        runId: String,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Int

    @Query("DELETE FROM agent_recovery_leases WHERE runId = :runId AND ownerId = :ownerId")
    suspend fun releaseLease(runId: String, ownerId: String): Int
}
