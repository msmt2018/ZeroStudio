package com.zerostudio.ai.agent.storage.android

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AgentPermissionDao {
    @Query("SELECT * FROM agent_permission_profiles WHERE profileId = :profileId LIMIT 1")
    suspend fun findProfile(profileId: String): AgentPermissionProfileEntity?

    @Query("SELECT * FROM agent_permission_profiles ORDER BY profileId ASC")
    suspend fun allProfiles(): List<AgentPermissionProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(entity: AgentPermissionProfileEntity)

    @Query("DELETE FROM agent_permission_profiles WHERE profileId = :profileId")
    suspend fun deleteProfile(profileId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAudit(entity: AgentPermissionAuditEntity): Long

    @Query(
        """
        SELECT * FROM agent_permission_audit
        WHERE runId = :runId
        ORDER BY occurredAtEpochMillis DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun auditForRun(runId: String, limit: Int): List<AgentPermissionAuditEntity>

    @Query(
        """
        SELECT * FROM agent_permission_audit
        ORDER BY occurredAtEpochMillis DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun recentAudit(limit: Int): List<AgentPermissionAuditEntity>

    @Query(
        """
        DELETE FROM agent_permission_audit
        WHERE id NOT IN (
            SELECT id FROM agent_permission_audit
            ORDER BY occurredAtEpochMillis DESC, id DESC
            LIMIT :maxRecords
        )
        """,
    )
    suspend fun trimAudit(maxRecords: Int): Int
}
