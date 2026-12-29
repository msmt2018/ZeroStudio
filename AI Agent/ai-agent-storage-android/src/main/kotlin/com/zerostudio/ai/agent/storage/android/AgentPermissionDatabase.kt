package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AgentPermissionProfileEntity::class,
        AgentPermissionAuditEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AgentPermissionDatabase : RoomDatabase() {
    abstract fun permissionDao(): AgentPermissionDao

    companion object {
        const val DEFAULT_DATABASE_NAME = "zerostudio-agent-permissions.db"
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE agent_permission_audit ADD COLUMN invocationDigest TEXT",
                )
            }
        }


        fun open(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME,
        ): AgentPermissionDatabase {
            require(databaseName.isNotBlank())
            return Room.databaseBuilder(
                context.applicationContext,
                AgentPermissionDatabase::class.java,
                databaseName,
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
