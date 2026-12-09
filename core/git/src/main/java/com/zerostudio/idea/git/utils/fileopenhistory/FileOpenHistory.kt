package com.zerostudio.idea.git.utils.fileopenhistory

import com.zerostudio.idea.git.settings.FileEditedPos
import kotlinx.serialization.Serializable

/**
 * remember file opened history
 */
@Serializable
data class FileOpenHistory (
    var storage:MutableMap<String, FileEditedPos> = mutableMapOf(),

)
