package com.zerostudio.idea.fragments.sidebar.datatree

import androidx.documentfile.provider.DocumentFile
import com.zerostudio.idea.eventbus.events.Event
import java.io.File

/** 支持File和DocumentFile的点击事件 */
sealed class FileSystemClickEvent : Event() {
  data class FileClick(val file: File) : FileSystemClickEvent()

  data class DocumentClick(val document: DocumentFile) : FileSystemClickEvent()
}

/** 支持File和DocumentFile的长按事件 */
sealed class FileSystemLongClickEvent : Event() {
  data class FileLongClick(val file: File) : FileSystemLongClickEvent()

  data class DocumentLongClick(val document: DocumentFile) : FileSystemLongClickEvent()
}
