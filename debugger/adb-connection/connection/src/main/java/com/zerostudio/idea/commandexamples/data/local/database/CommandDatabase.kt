package com.zerostudio.idea.commandexamples.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.zerostudio.idea.commandexamples.data.local.model.CommandEntity
import com.zerostudio.idea.core.common.converters.StringListConverter

@Database(entities = [CommandEntity::class], version = 2, exportSchema = false)
@TypeConverters(StringListConverter::class)
abstract class CommandDatabase : RoomDatabase() {
    abstract fun commandDao(): CommandDao
}