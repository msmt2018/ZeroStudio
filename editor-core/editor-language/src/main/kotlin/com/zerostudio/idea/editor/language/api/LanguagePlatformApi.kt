package com.zerostudio.idea.editor.language.api

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.core.api.CancellationProbe
import com.zerostudio.idea.editor.language.core.api.NeverCancelled
import com.zerostudio.idea.editor.language.core.api.OperationBudget
import java.util.Collections
import java.util.LinkedHashMap

/** Stable identity for a language frontend implementation. */
@JvmInline
value class FrontendId(val value: String) {
  init {
    require(value.isNotBlank())
  }
}

/** Language-specific element kind; values are namespaced by the frontend. */
@JvmInline
value class ElementKindId(val value: String) {
  init {
    require(value.isNotBlank())
  }
}

/** Opaque stable identity within one document/frontend revision. */
@JvmInline
value class ElementId(val value: String) {
  init {
    require(value.isNotBlank())
  }
}

/** Immutable identity of a parsed document in a specific frontend revision. */
data class LanguageFileIdentity(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val languageId: String,
  val frontendId: FrontendId,
  val frontendRevision: String,
) {
  init {
    require(languageId.isNotBlank())
    require(frontendRevision.isNotBlank())
  }
}

/** Structural categories are intentionally open through [ElementKindId]. */
enum class ElementCategory {
  FILE,
  MODULE,
  PACKAGE,
  NAMESPACE,
  DECLARATION,
  TYPE,
  PARAMETER,
  EXPRESSION,
  STATEMENT,
  REFERENCE,
  COMMENT,
  TRIVIA,
  ERROR,
  OTHER,
}

/** Source provenance of a language element. */
enum class ElementOrigin {
  SOURCE,
  GENERATED,
  INJECTED,
  DECOMPILED,
  SYNTHETIC,
}

/**
 * Immutable language-neutral element record.
 *
 * Child IDs are flat references rather than recursive objects. A snapshot can therefore expose
 * bounded child pages without forcing consumers to materialize a complete syntax tree.
 */
class LanguageElement(
  val id: ElementId,
  val kind: ElementKindId,
  val category: ElementCategory,
  val range: TextRange,
  val selectionRange: TextRange = range,
  val name: String? = null,
  val parentId: ElementId? = null,
  childIds: List<ElementId> = emptyList(),
  attributes: Map<String, String> = emptyMap(),
  val origin: ElementOrigin = ElementOrigin.SOURCE,
) {
  val childIds: List<ElementId> = Collections.unmodifiableList(childIds.toList())
  val attributes: Map<String, String> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(selectionRange.start.byteOffset >= range.start.byteOffset)
    require(selectionRange.end.byteOffset <= range.end.byteOffset)
    require(this.childIds.distinct().size == this.childIds.size)
    require(this.attributes.keys.none { it.isBlank() })
  }
}

/** Bounded page of direct child elements. */
class ElementPage(
  val parentId: ElementId,
  val offset: Long,
  elements: List<LanguageElement>,
  val nextOffset: Long?,
  val isComplete: Boolean,
) {
  val elements: List<LanguageElement> = Collections.unmodifiableList(elements.toList())

  init {
    require(offset >= 0L)
    require(this.elements.isNotEmpty() || nextOffset == null)
    require(nextOffset == null || nextOffset > offset)
    require(isComplete == (nextOffset == null)) {
      "A complete element page must not expose a continuation, and an incomplete page must expose one"
    }
    require(this.elements.all { it.parentId == parentId })
    require(this.elements.map { it.id }.distinct().size == this.elements.size)
  }
}

/** Immutable structure snapshot. Implementations must reject access after close. */
interface LanguageStructureSnapshot : AutoCloseable {
  val identity: LanguageFileIdentity
  val rootId: ElementId
  val isComplete: Boolean

  fun find(id: ElementId): LanguageElement?

  fun children(parentId: ElementId, offset: Long = 0L, limit: Int): ElementPage

  override fun close()
}

/** Borrowed document input for a language frontend. */
data class LanguageFile(
  val snapshot: DocumentSnapshot,
  val language: LanguageDescriptor,
  val path: String? = null,
  val projectId: String? = null,
) {
  init {
    require(path == null || path.isNotBlank())
    require(projectId == null || projectId.isNotBlank())
  }
}

/** Language element traversal direction. */
enum class TraversalOrder {
  PRE_ORDER,
  POST_ORDER,
  BREADTH_FIRST,
}

/** Query predicate over neutral immutable element records. */
fun interface ElementPredicate {
  fun matches(element: LanguageElement): Boolean
}

/** Bounded traversal request. */
data class ElementTraversalRequest(
  val startId: ElementId,
  val order: TraversalOrder = TraversalOrder.PRE_ORDER,
  val maxElements: Int = 10_000,
  val maxDepth: Int = 256,
  val cancellation: CancellationProbe = NeverCancelled,
) {
  init {
    require(maxElements > 0)
    require(maxDepth > 0)
  }
}

/** Visitor callback; returning false stops traversal immediately. */
fun interface LanguageElementVisitor {
  fun visit(element: LanguageElement, depth: Int): Boolean
}

/** Token kinds are frontend-owned identifiers, not syntax-highlighting scopes. */
@JvmInline
value class TokenKindId(val value: String) {
  init {
    require(value.isNotBlank())
  }
}

enum class TokenChannel {
  DEFAULT,
  TRIVIA,
  COMMENT,
  ERROR,
}

/** Immutable lexical token using canonical UTF-8 byte ranges. */
data class LanguageToken(
  val kind: TokenKindId,
  val range: TextRange,
  val channel: TokenChannel = TokenChannel.DEFAULT,
  val stateBefore: Long = 0L,
  val stateAfter: Long = 0L,
) {
  init {
    require(!range.isEmpty)
  }
}

/** Input for a bounded lexer operation. */
data class LexerRequest(
  val file: LanguageFile,
  val range: TextRange,
  val initialState: Long = 0L,
  val maxTokens: Int = 100_000,
  val budget: OperationBudget = OperationBudget(),
) {
  init {
    require(range.end.byteOffset <= file.snapshot.byteLength)
    require(maxTokens > 0)
    require(range.length <= budget.maxInputBytes)
  }
}

/** Bounded lexer output with continuation state. */
data class LexerResult(
  val tokens: List<LanguageToken>,
  val nextOffset: Long?,
  val finalState: Long,
  val isComplete: Boolean,
) {
  init {
    require(tokens.size >= 0)
    var previousEnd = -1L
    tokens.forEach {
      require(it.range.start.byteOffset >= previousEnd)
      previousEnd = it.range.end.byteOffset
    }
    require(nextOffset == null || nextOffset >= 0L)
    require(isComplete || nextOffset != null)
  }
}

/** Restartable lexer contract. */
interface LanguageLexer : AutoCloseable {
  val id: FrontendId
  val revision: String

  suspend fun lex(request: LexerRequest): LexerResult

  override fun close()
}

/** Parse request with explicit bounded-work and cancellation controls. */
data class ParserRequest(
  val file: LanguageFile,
  val requestedRange: TextRange? = null,
  val budget: OperationBudget = OperationBudget(),
  val cancellation: CancellationProbe = NeverCancelled,
) {
  init {
    requestedRange?.let {
      require(it.end.byteOffset <= file.snapshot.byteLength)
      require(it.length <= budget.maxInputBytes)
    }
  }
}

/** Parser output is a closeable neutral snapshot, not a frontend-native tree. */
interface LanguageParser : AutoCloseable {
  val id: FrontendId
  val revision: String

  suspend fun parse(request: ParserRequest): LanguageStructureSnapshot

  override fun close()
}

/** Capabilities actually implemented by one frontend instance. */
data class LanguageFrontendCapabilities(
  val lexicalTokens: Boolean = false,
  val syntaxStructure: Boolean = false,
  val incrementalUpdates: Boolean = false,
  val declarations: Boolean = false,
  val references: Boolean = false,
  val semanticResolution: Boolean = false,
  val documentation: Boolean = false,
) {
  init {
    require(!incrementalUpdates || syntaxStructure)
    require(!semanticResolution || declarations)
  }
}

/** Neutral frontend contract. Native parser/compiler objects must remain behind this boundary. */
interface LanguageFrontend : AutoCloseable {
  val id: FrontendId
  val revision: String
  val supportedLanguages: Set<String>
  val capabilities: LanguageFrontendCapabilities

  fun supports(language: LanguageDescriptor): Boolean =
    "*" in supportedLanguages || language.id.value in supportedLanguages

  suspend fun open(file: LanguageFile, request: ParserRequest): LanguageStructureSnapshot

  override fun close()
}

/** Document/version tuple used to reject stale structure or semantic results. */
data class LanguageInputRevision(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val frontendId: FrontendId,
  val frontendRevision: String,
) {
  init {
    require(frontendRevision.isNotBlank())
  }
}
