package com.zerostudio.idea.editor.document.io.external

enum class ReloadConflictChoice { KEEP_LOCAL, RELOAD_EXTERNAL, OPEN_EXTERNAL_COPY, COMPARE, MERGE }

data class ReloadConflict(
  val documentIsDirty: Boolean,
  val localVersion: Long,
  val externalRevision: String?,
)

class DocumentReloadConflictResolver {
  fun allowedChoices(conflict: ReloadConflict): Set<ReloadConflictChoice> =
    if (conflict.documentIsDirty) {
      setOf(
        ReloadConflictChoice.KEEP_LOCAL,
        ReloadConflictChoice.RELOAD_EXTERNAL,
        ReloadConflictChoice.OPEN_EXTERNAL_COPY,
        ReloadConflictChoice.COMPARE,
        ReloadConflictChoice.MERGE,
      )
    } else {
      setOf(ReloadConflictChoice.RELOAD_EXTERNAL, ReloadConflictChoice.COMPARE)
    }

  fun validate(conflict: ReloadConflict, choice: ReloadConflictChoice) {
    require(choice in allowedChoices(conflict)) { "Reload conflict choice is not valid for this document state" }
  }
}