package com.zerostudio.ai.agent.storage.android

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "agent_permission_profiles",
    indices = [Index(value = ["updatedAtEpochMillis"])],
)
data class AgentPermissionProfileEntity(
    @PrimaryKey val profileId: String,
    val updatedAtEpochMillis: Long,
    val payload: String,
)

@Entity(
    tableName = "agent_permission_audit",
    indices = [
        Index(value = ["runId", "occurredAtEpochMillis"]),
        Index(value = ["occurredAtEpochMillis"]),
        Index(value = ["toolId", "occurredAtEpochMillis"]),
    ],
)
data class AgentPermissionAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val runId: String,
    val invocationId: String,
    val toolId: String,
    val workspaceId: String,
    val requestedCapabilitiesJson: String,
    val risk: String,
    val decision: String,
    val reasonCode: String,
    val occurredAtEpochMillis: Long,
    val invocationDigest: String? = null,
)
