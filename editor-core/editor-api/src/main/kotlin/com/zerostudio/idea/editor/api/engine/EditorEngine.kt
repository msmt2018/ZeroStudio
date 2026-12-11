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
  PINNED_LINE_NUMBERS,
  STICKY_SCROLL,
  WHITESPACE_RENDERING,
  SOFT_WRAP,
  SOFT_WRAP_INDICATORS,
  LIGATURES,
  SCALABLE_TEXT_SIZE,
  TEXT_ACTIONS,
  CONTEXT_MENU,
  MAGNIFIER,
  DIAGNOSTIC_TOOLTIP,
  LINE_INFO_PANEL,
  WORD_BOUNDARY_CUSTOMIZATION,
  URL_WORD_SELECTION,
  EDITOR_EVENTS,
  EDITORCONFIG,
  FINAL_NEWLINE_POLICY,
  TRAILING_WHITESPACE_POLICY,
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
  init {
    require(supported.intersect(experimental).isEmpty()) {
      "A feature cannot be both supported and experimental"
    }
    require(supported.intersect(unsupported).isEmpty()) {
      "A feature cannot be both supported and unsupported"
    }
    require(experimental.intersect(unsupported).isEmpty()) {
      "A feature cannot be both experimental and unsupported"
    }
  }

  fun supports(feature: EngineFeature): Boolean = feature in supported
  fun isExperimental(feature: EngineFeature): Boolean = feature in experimental
  fun isUnsupported(feature: EngineFeature): Boolean = feature in unsupported
}

interface EditorEngine : AutoCloseable {
  /** Compact compatibility view of the engine's declared feature sets. */
  val capabilities: EngineCapabilities

  /**
   * Complete, immutable capability report for UI and orchestration decisions.
   *
   * Engines with provider-specific diagnostics should override this property and supply detailed
   * [EngineFeatureAvailability] values. The default preserves compatibility with existing engine
   * implementations while distinguishing unsupported features from features the engine has not
   * declared.
   */
  val capabilitySnapshot: EngineCapabilitySnapshot
    get() = capabilities.toSnapshot()
  fun createSession(document: EditorDocument, configuration: EditorConfiguration = EditorConfiguration()): EditorSession
}
