package com.zerostudio.idea.qstiles.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.zerostudio.idea.qstiles.data.dao.TileLogDao
import com.zerostudio.idea.qstiles.data.model.TileLogEntity

@Database(
    entities = [TileLogEntity::class],
    version = 2,
    exportSchema = false
)
abstract class TileLogDatabase : RoomDatabase() {
    abstract fun dao(): TileLogDao
}