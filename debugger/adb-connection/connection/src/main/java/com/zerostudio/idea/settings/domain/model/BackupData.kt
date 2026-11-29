package com.zerostudio.idea.settings.domain.model

import com.zerostudio.idea.commandexamples.data.local.model.CommandEntity
import com.zerostudio.idea.qstiles.data.model.TileLogEntity
import com.zerostudio.idea.qstiles.domain.model.TileConfig
import com.zerostudio.idea.shell.common.data.model.BookmarkEntity
import kotlinx.serialization.Serializable

@Serializable
data class BackupData(
    val settings: Map<String, String?>? = null,
    val commands: List<CommandEntity>? = null,
    val bookmarks: List<BookmarkEntity>? = null,
    val tiles: List<TileConfig>? = null,
    val tileLogs: List<TileLogEntity>? = null,
    val backupTime: String,
    val backupType: String,
    val backupMode: String
)
