package com.zerostudio.idea.shell.wifi_adb_shell.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.zerostudio.idea.shell.wifi_adb_shell.data.local.model.WifiAdbDeviceEntity

@Database(
    entities = [WifiAdbDeviceEntity::class],
    version = 1,
    exportSchema = false
)
abstract class WifiAdbDeviceDatabase : RoomDatabase() {
    abstract fun wifiAdbDeviceDao(): WifiAdbDeviceDao
}