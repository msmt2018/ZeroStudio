package com.zerostudio.ai.agent.storage.android

import android.content.Context
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryStore
import com.zerostudio.ai.agent.runtime.TransactionalAgentRunRecoveryStore

/**
 * Owns the Room database and the runtime recovery-store adapter as one closeable resource.
 *
 * Keep one instance for the application process. Close it only when the owning application
 * component is being torn down; do not create one database instance per Agent run.
 */
class AgentRecoveryStorage private constructor(
    val database: AgentRecoveryDatabase,
    val store: AgentRunRecoveryStore,
) : AutoCloseable {
    override fun close() {
        database.close()
    }

    companion object {
        fun open(
            context: Context,
            databaseName: String = AgentRecoveryDatabase.DEFAULT_DATABASE_NAME,
        ): AgentRecoveryStorage {
            val database = AgentRecoveryDatabase.open(context, databaseName)
            val store = TransactionalAgentRunRecoveryStore(
                RoomAgentRunRecoveryDatabase(database),
            )
            return AgentRecoveryStorage(database, store)
        }
    }
}
