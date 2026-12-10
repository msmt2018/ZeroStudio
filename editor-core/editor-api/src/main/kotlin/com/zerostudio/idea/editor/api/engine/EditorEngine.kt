package com.zerostudio.idea.editor.api.engine

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession

enum class EngineFeature {
  DOCUMENT_TRANSACTIONS,
  UNDO_REDO,
  MULTI_CURSOR,
  MULTI_SELECTION,
  RECTANGULAR_SELECTION,
  IME_COMPOSING,
  HARDWARE_KEYBOARD,
  CLIPBOARD,
  AUTO_INDENT,
  AUTO_CLOSE_PAIRS,
  BRACKET_MATCHING,
  CODE_COMPLETION,
  SIGNATURE_HELP,
  HOVER,
  SYNTAX_HIGHLIGHTING,
  INCREMENTAL_PARSING,
  DIAGNOSTICS,
  DOCUMENT_SYMBOLS,
  FOLDING,
  FORMATTING,
  CODE_ACTIONS,
  QUICK_FIXES,
  GO_TO_DEFINITION,
  FIND_REFERENCES,
  FIND_IMPLEMENTATIONS,
  WORKSPACE_SYMBOLS,
  INLAY_HINTS,
  CODE_LENS,
  SEMANTIC_TOKENS,
  RENAME_SYMBOL,
  EXTRACT_REFACTORING,
  ORGANIZE_IMPORTS,
  SNIPPETS,
  KEYMAPS,
  SEARCH,
  REPLACE,
  DIFF,
  MINIMAP,
  LINE_NUMBERS,
  RELATIVE_LINE_NUMBERS,
  SOFT_WRAP,
  LARGE_FILE_PAGING,
  STREAMING_IO,
  ENCODING_DETECTION,
  ENCODING_PRESERVATION,
  LINE_ENDING_PRESERVATION,
  EXTERNAL_CHANGE_DETECTION,
  CRASH_RECOVERY,
  LSP,
}

data class EngineCapabilities(
  val supported: Set<EngineFeature>,
  val experimental: Set<EngineFeature> = emptySet(),
  val unsupported: Set<EngineFeature> = emptySet(),
) {
  fun supports(feature: EngineFeature): Boolean = feature in supported
}

interface EditorEngine : AutoCloseable {
  val capabilities: EngineCapabilities
  fun createSession(document: EditorDocument, configuration: EditorConfiguration = EditorConfiguration()): EditorSession
}
