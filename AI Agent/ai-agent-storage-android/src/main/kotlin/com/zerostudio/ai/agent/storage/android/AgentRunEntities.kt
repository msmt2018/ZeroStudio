package com.zerostudio.ai.agent.storage.android

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "agent_run_snapshots",
    primaryKeys = ["runId"],
    indices = [
        Index(value = ["status", "createdAtEpochMillis", "runId"]),
    ],
)
data class AgentRunSnapshotEntity(
    val runId: String,
    val sequence: Long,
    val status: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val payload: String,
)

@Entity(
    tableName = "agent_run_events",
    primaryKeys = ["runId", "sequence"],
    indices = [
        Index(value = ["runId", "occurredAtEpochMillis"]),
    ],
)
data class AgentRunEventEntity(
    val runId: String,
    val sequence: Long,
    val occurredAtEpochMillis: Long,
    val payload: String,
)
