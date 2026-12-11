package com.zerostudio.idea.editor.api.engine

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.api.session.EditorSession
import java.util.Collections
import java.util.LinkedHashSet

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

/**
 * Immutable compatibility declaration of the engine's feature sets.
 *
 * The supplied sets are copied and exposed as unmodifiable snapshots. An engine capability
 * declaration must not change after it has been published to a host or used to derive a
 * [EngineCapabilitySnapshot].
 *
 * This class retains the former data-class value API (components, copy, equality and hash code)
 * while enforcing collection ownership at the public boundary.
 */
class EngineCapabilities(
  supported: Set<EngineFeature>,
  experimental: Set<EngineFeature> = emptySet(),
  unsupported: Set<EngineFeature> = emptySet(),
) {
  val supported: Set<EngineFeature> = immutableFeatureSet(supported)
  val experimental: Set<EngineFeature> = immutableFeatureSet(experimental)
  val unsupported: Set<EngineFeature> = immutableFeatureSet(unsupported)

  init {
    require(this.supported.intersect(this.experimental).isEmpty()) {
      "A feature cannot be both supported and experimental"
    }
    require(this.supported.intersect(this.unsupported).isEmpty()) {
      "A feature cannot be both supported and unsupported"
    }
    require(this.experimental.intersect(this.unsupported).isEmpty()) {
      "A feature cannot be both experimental and unsupported"
    }
  }

  fun supports(feature: EngineFeature): Boolean = feature in supported
  fun isExperimental(feature: EngineFeature): Boolean = feature in experimental
  fun isUnsupported(feature: EngineFeature): Boolean = feature in unsupported

  operator fun component1(): Set<EngineFeature> = supported
  operator fun component2(): Set<EngineFeature> = experimental
  operator fun component3(): Set<EngineFeature> = unsupported

  fun copy(
    supported: Set<EngineFeature> = this.supported,
    experimental: Set<EngineFeature> = this.experimental,
    unsupported: Set<EngineFeature> = this.unsupported,
  ): EngineCapabilities = EngineCapabilities(supported, experimental, unsupported)

  override fun equals(other: Any?): Boolean =
    other is EngineCapabilities &&
      supported == other.supported &&
      experimental == other.experimental &&
      unsupported == other.unsupported

  override fun hashCode(): Int {
    var result = supported.hashCode()
    result = 31 * result + experimental.hashCode()
    result = 31 * result + unsupported.hashCode()
    return result
  }

  override fun toString(): String =
    "EngineCapabilities(supported=$supported, experimental=$experimental, unsupported=$unsupported)"

  private companion object {
    fun immutableFeatureSet(features: Set<EngineFeature>): Set<EngineFeature> =
      Collections.unmodifiableSet(LinkedHashSet(features))
  }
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
