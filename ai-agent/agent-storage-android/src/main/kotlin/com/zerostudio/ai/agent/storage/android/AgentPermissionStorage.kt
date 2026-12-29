package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.withTransaction
import com.zerostudio.ai.agent.runtime.AgentPermissionAuditSink
import com.zerostudio.ai.agent.runtime.AgentPermissionProfile
import com.zerostudio.ai.agent.runtime.AgentPermissionProfileStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

/** Mutable profile-management port layered over the runtime's read-only profile lookup. */
interface AgentPermissionProfileRepository : AgentPermissionProfileStore {
    suspend fun put(profile: AgentPermissionProfile)
    suspend fun remove(profileId: String): Boolean
    suspend fun all(): List<AgentPermissionProfile>
}

/** Read-only query port for the durable permission audit trail. */
interface AgentPermissionAuditRepository {
    suspend fun recent(limit: Int = 1_000): List<com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord>
    suspend fun forRun(
        runId: String,
        limit: Int = 1_000,
    ): List<com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord>
}

/**
 * Application-scoped owner for permission profiles and append-only audit records.
 * No permissive profile is seeded: a missing profile remains fail-closed at runtime.
 */
class AgentPermissionStorage private constructor(
    val database: AgentPermissionDatabase,
    val profiles: AgentPermissionProfileRepository,
    val audit: AgentPermissionAuditSink,
    val auditRepository: AgentPermissionAuditRepository,
) : AutoCloseable {
    override fun close() {
        database.close()
    }

    companion object {
        fun open(
            context: Context,
            databaseName: String = AgentPermissionDatabase.DEFAULT_DATABASE_NAME,
        ): AgentPermissionStorage {
            val database = AgentPermissionDatabase.open(context, databaseName)
            val json = Json {
                encodeDefaults = true
                ignoreUnknownKeys = false
                explicitNulls = true
            }
            val dao = database.permissionDao()
            val profiles = RoomAgentPermissionProfileRepository(dao, json)
            val audit = RoomAgentPermissionAuditRepository(database, dao, json)
            return AgentPermissionStorage(database, profiles, audit, audit)
        }
    }
}

private class RoomAgentPermissionProfileRepository(
    private val dao: AgentPermissionDao,
    private val json: Json,
) : AgentPermissionProfileRepository {
    override suspend fun find(profileId: String): AgentPermissionProfile? =
        dao.findProfile(profileId)?.let { json.decodeFromString<AgentPermissionProfile>(it.payload) }

    override suspend fun put(profile: AgentPermissionProfile) {
        dao.upsertProfile(
            AgentPermissionProfileEntity(
                profileId = profile.id,
                updatedAtEpochMillis = System.currentTimeMillis().coerceAtLeast(1L),
                payload = json.encodeToString(profile),
            ),
        )
    }

    override suspend fun remove(profileId: String): Boolean =
        dao.deleteProfile(profileId) == 1

    override suspend fun all(): List<AgentPermissionProfile> =
        dao.allProfiles().map { json.decodeFromString<AgentPermissionProfile>(it.payload) }
}

private class RoomAgentPermissionAuditRepository(
    private val database: AgentPermissionDatabase,
    private val dao: AgentPermissionDao,
    private val json: Json,
) : AgentPermissionAuditSink, AgentPermissionAuditRepository {
    override suspend fun record(
        record: com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord,
    ) {
        database.withTransaction {
            dao.insertAudit(
                AgentPermissionAuditEntity(
                    runId = record.runId,
                    invocationId = record.invocationId,
                    toolId = record.toolId,
                    workspaceId = record.workspaceId,
                    requestedCapabilitiesJson = json.encodeToString(record.requestedCapabilities.sorted()),
                    risk = record.risk.name,
                    decision = record.decision.name,
                    reasonCode = record.reasonCode,
                    occurredAtEpochMillis = record.occurredAtEpochMillis,
                    invocationDigest = record.invocationDigest,
                ),
            )
            dao.trimAudit(MAX_AUDIT_RECORDS)
        }
    }

    override suspend fun recent(
        limit: Int,
    ): List<com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord> =
        dao.recentAudit(limit.coerceIn(1, MAX_QUERY_LIMIT)).map(::toRecord)

    override suspend fun forRun(
        runId: String,
        limit: Int,
    ): List<com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord> =
        dao.auditForRun(runId, limit.coerceIn(1, MAX_QUERY_LIMIT)).map(::toRecord)

    private fun toRecord(entity: AgentPermissionAuditEntity) =
        com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord(
            runId = entity.runId,
            invocationId = entity.invocationId,
            toolId = entity.toolId,
            workspaceId = entity.workspaceId,
            requestedCapabilities = json.decodeFromString<List<String>>(entity.requestedCapabilitiesJson).toSet(),
            risk = com.zerostudio.ai.agent.api.AgentToolRisk.valueOf(entity.risk),
            decision = com.zerostudio.ai.agent.api.AgentPermissionDecision.valueOf(entity.decision),
            reasonCode = entity.reasonCode,
            occurredAtEpochMillis = entity.occurredAtEpochMillis,
            invocationDigest = entity.invocationDigest,
        )

    private companion object {
        const val MAX_AUDIT_RECORDS = 50_000
        const val MAX_QUERY_LIMIT = 10_000
    }
}
