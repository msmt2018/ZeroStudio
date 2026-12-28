package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AgentPermissionProfileEntity::class,
        AgentPermissionAuditEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AgentPermissionDatabase : RoomDatabase() {
    abstract fun permissionDao(): AgentPermissionDao

    companion object {
        const val DEFAULT_DATABASE_NAME = "zerostudio-agent-permissions.db"

        fun open(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): AgentPermissionDatabase {
            require(databaseName.isNotBlank())
            return Room.databaseBuilder(
                context.applicationContext,
                AgentPermissionDatabase::class.java,
                databaseName,
            ).build()
        }
    }
}
