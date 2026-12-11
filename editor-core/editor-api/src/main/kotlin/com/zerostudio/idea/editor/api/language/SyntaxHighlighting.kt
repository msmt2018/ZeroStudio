package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashSet
import java.nio.charset.StandardCharsets.UTF_8

/**
 * Describes how much of a requested syntax range was analyzed.
 *
 * PARTIAL means the provider intentionally returned only a bounded subset and can continue
 * from a later request. TRUNCATED means an execution or memory budget prevented a complete
 * result and the caller must not present the result as complete.
 */
enum class SyntaxHighlightCompleteness {
  COMPLETE,
  PARTIAL,
  TRUNCATED,
}

/**
 * A version-bound request for local syntax analysis.
 *
 * [range] is expressed in the Editor API's UTF-8 byte-offset coordinate system. Providers must
 * map it to their parser's native coordinate system using a version-stable document snapshot.
 * Implementations must not flatten a large document to satisfy this request.
 */
data class SyntaxHighlightRequest(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val range: TextRange,
  val maximumTokens: Int = 100_000,
  val maximumEstimatedResultBytes: Long = 8L * 1024L * 1024L,
) {
  init {
    require(maximumTokens > 0)
    require(maximumEstimatedResultBytes > 0L)
  }
}

/**
 * Immutable syntax output for one exact document version and requested range.
 *
 * Token ranges may overlap because nested scopes and embedded languages can contribute
 * independent captures. Consumers must preserve [completeness] and diagnostics rather than
 * silently treating a bounded or truncated result as a complete syntax tree.
 */
class SyntaxHighlightResult(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val requestedRange: TextRange,
  tokens: List<SyntaxToken>,
  val completeness: SyntaxHighlightCompleteness,
  diagnostics: List<Diagnostic> = emptyList(),
  val providerId: String,
  val grammarId: String? = null,
  val grammarVersion: String? = null,
  val profileRevision: Long? = null,
  val treeRevision: Long? = null,
) {
  /** Unmodifiable snapshots; caller-owned collections are never retained. */
  val tokens: List<SyntaxToken> = Collections.unmodifiableList(
    tokens.map { token ->
      token.copy(modifiers = Collections.unmodifiableSet(LinkedHashSet(token.modifiers)))
    },
  )
  val diagnostics: List<Diagnostic> = Collections.unmodifiableList(
    diagnostics.map { diagnostic ->
      diagnostic.copy(
        tags = Collections.unmodifiableSet(LinkedHashSet(diagnostic.tags)),
        relatedInformation = Collections.unmodifiableList(diagnostic.relatedInformation.toList()),
      )
    },
  )

  /**
   * Deterministic upper-bound estimate used to enforce the request's result budget.
   * It accounts for UTF-8 payload bytes and fixed per-object/reference overhead; it is not a
   * measurement of the JVM heap footprint.
   */
  val estimatedResultBytes: Long = estimateResultBytes()

  private fun estimateResultBytes(): Long {
    var total = 0L
    fun add(value: Long) {
      total = if (Long.MAX_VALUE - total < value) Long.MAX_VALUE else total + value
    }
    fun addText(value: String?) {
      if (value != null) add(value.toByteArray(UTF_8).size.toLong())
    }

    this.tokens.forEach { token ->
      add(32L)
      addText(token.scope)
      token.modifiers.forEach { modifier ->
        add(8L)
        addText(modifier)
      }
    }
    this.diagnostics.forEach { diagnostic ->
      add(64L)
      addText(diagnostic.message)
      addText(diagnostic.source)
      addText(diagnostic.code)
      addText(diagnostic.codeDescriptionUri)
      diagnostic.tags.forEach { tag ->
        add(8L)
        addText(tag)
      }
      diagnostic.relatedInformation.forEach { related ->
        add(48L)
        addText(related.uri)
        addText(related.message)
      }
    }
    return total
  }

  /** False for late results produced for another request/version/range. */
  fun isFor(request: SyntaxHighlightRequest): Boolean =
    documentId == request.documentId &&
      documentVersion == request.documentVersion &&
      requestedRange == request.range

  init {
    require(providerId.isNotBlank())
    require(grammarId == null || grammarId.isNotBlank())
    require(grammarVersion == null || grammarVersion.isNotBlank())
    require(profileRevision == null || profileRevision >= 0L)
    require(treeRevision == null || treeRevision >= 0L)
    require(this.tokens.all { token ->
      token.range.start.byteOffset >= requestedRange.start.byteOffset &&
        token.range.end.byteOffset <= requestedRange.end.byteOffset
    }) {
      "Syntax token ranges must be contained in the requested range"
    }
    require(this.diagnostics.all { diagnostic ->
      diagnostic.range.start.byteOffset >= requestedRange.start.byteOffset &&
        diagnostic.range.end.byteOffset <= requestedRange.end.byteOffset
    }) {
      "Syntax diagnostic ranges must be contained in the requested range"
    }
  }
}

/**
 * Production provider boundary for local syntax highlighting.
 *
 * ZeroStudio's local implementation is the Windbell TSH engine in
 * Android-Windbell-TreeSitter/android-tree-sitter. The adapter belongs in
 * editor-language-ats and must use TSH's parser/query/ATS capture and style APIs. This API
 * module intentionally does not embed a second tokenizer, parser, Tree-sitter JNI binding,
 * TSH runtime, or renderer.
 *
 * Implementations must honor document versions, cancellation, bounded result budgets and
 * the provider's grammar/profile revisions. A stale result must never be published.
 */
interface SyntaxHighlightProvider {
  val providerId: String

  fun supports(language: LanguageDescriptor): Boolean

  suspend fun highlight(request: SyntaxHighlightRequest): SyntaxHighlightResult
}
