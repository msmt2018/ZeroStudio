package com.zerostudio.idea.editorcore.api

/** Optional engine services are discoverable without coupling consumers to implementations. */
public enum class EditorCapability {
  LARGE_FILE_EDITING,
  BYTE_PRESERVING_IO,
  PAGED_DOCUMENT_WINDOW,
  UNDO_REDO,
  INCREMENTAL_SEARCH,
  SYNTAX_HIGHLIGHTING,
  LANGUAGE_SERVER,
  DIAGNOSTICS,
  CODE_FOLDING,
  DIFF,
}
