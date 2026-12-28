package com.zerostudio.ai.agent.storage.android

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "agent_recovery_checkpoints",
    primaryKeys = ["runId"],
    indices = [Index(value = ["updatedAtEpochMillis"])],
)
data class AgentRecoveryCheckpointEntity(
    val runId: String,
    val checkpointVersion: Long,
    val updatedAtEpochMillis: Long,
    val payload: String,
)

@Entity(
    tableName = "agent_tool_invocation_ledger",
    primaryKeys = ["runId", "invocationId"],
    indices = [
        Index(value = ["runId", "state"]),
        Index(value = ["updatedAtEpochMillis"]),
    ],
)
data class AgentToolInvocationEntity(
    val runId: String,
    val invocationId: String,
    val state: String,
    val updatedAtEpochMillis: Long,
    val payload: String,
)

@Entity(
    tableName = "agent_recovery_leases",
    primaryKeys = ["runId"],
    indices = [Index(value = ["leaseUntilEpochMillis"])],
)
data class AgentRecoveryLeaseEntity(
    val runId: String,
    val ownerId: String,
    val leaseUntilEpochMillis: Long,
)
