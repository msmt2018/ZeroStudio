package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AgentRunSnapshotEntity::class,
        AgentRunEventEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AgentRunRoomDatabase : RoomDatabase() {
    abstract fun agentRunDao(): AgentRunDao

    companion object {
        const val DEFAULT_DATABASE_NAME = "zerostudio-agent-runs.db"

        fun open(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): AgentRunRoomDatabase {
            require(databaseName.isNotBlank())
            return Room.databaseBuilder(
                context.applicationContext,
                AgentRunRoomDatabase::class.java,
                databaseName,
            ).build()
        }
    }
}
