package com.zerostudio.idea.editor.document.io.save

enum class SaveStage { SNAPSHOT, SERIALIZING, WRITING, PREPARING, COMMITTING, COMPLETED }

data class SaveProgress(
  val stage: SaveStage,
  val snapshotBytes: Long,
  val outputBytes: Long,
  val totalSnapshotBytes: Long,
) {
  init {
    require(snapshotBytes >= 0L && outputBytes >= 0L && totalSnapshotBytes >= 0L)
  }
}