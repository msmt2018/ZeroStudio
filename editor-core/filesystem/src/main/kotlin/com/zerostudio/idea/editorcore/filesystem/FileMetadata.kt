package com.zerostudio.idea.editorcore.filesystem

data class FileMetadata(
  val name: String,
  val isDirectory: Boolean,
  val isFile: Boolean,
  val sizeBytes: Long?,
  val lastModifiedMillis: Long?,
  val mimeType: String?,
  val canRead: Boolean,
  val canWrite: Boolean,
)
