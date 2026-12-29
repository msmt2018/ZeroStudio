package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AgentRecoveryCheckpointEntity::class,
        AgentToolInvocationEntity::class,
        AgentRecoveryLeaseEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AgentRecoveryDatabase : RoomDatabase() {
    abstract fun recoveryDao(): AgentRecoveryDao

    companion object {
        const val DEFAULT_DATABASE_NAME = "zerostudio-agent-recovery.db"

        fun open(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): AgentRecoveryDatabase {
            require(databaseName.isNotBlank())
            return Room.databaseBuilder(
                context.applicationContext,
                AgentRecoveryDatabase::class.java,
                databaseName,
            ).build()
        }
    }
}
