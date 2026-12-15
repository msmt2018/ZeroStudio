package com.zerostudio.idea.flow.event.editor.model

/** Stable origin classification for a committed document transaction. */
public enum class CommitOrigin {
  USER,
  FORMATTER,
  COMPLETION,
  CODE_ACTION,
  REFACTORING,
  UNDO_REDO,
  EXTERNAL_CHANGE,
  SYSTEM,
  COLLABORATION,
}
