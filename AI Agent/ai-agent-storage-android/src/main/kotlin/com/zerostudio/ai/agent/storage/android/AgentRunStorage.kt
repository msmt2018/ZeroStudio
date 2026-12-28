package com.zerostudio.ai.agent.storage.android

import android.content.Context
import com.zerostudio.ai.agent.runtime.AgentRunStore
import com.zerostudio.ai.agent.runtime.TransactionalAgentRunStore

/**
 * Owns the Room database and durable run-store adapter as one application-scoped resource.
 *
 * This database stores AgentRunSnapshot and AgentEventEnvelope history. Crash-recovery
 * checkpoints and invocation ledgers remain owned by [AgentRecoveryStorage].
 */
class AgentRunStorage private constructor(
    val database: AgentRunRoomDatabase,
    val store: AgentRunStore,
) : AutoCloseable {
    override fun close() {
        database.close()
    }

    companion object {
        fun open(
            context: Context,
            databaseName: String = AgentRunRoomDatabase.DEFAULT_DATABASE_NAME,
        ): AgentRunStorage {
            val database = AgentRunRoomDatabase.open(context, databaseName)
            return AgentRunStorage(
                database = database,
                store = TransactionalAgentRunStore(RoomAgentRunDatabase(database)),
            )
        }
    }
}
