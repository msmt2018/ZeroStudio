package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Version-pinned input for document outline and symbol extraction.
 *
 * The snapshot is borrowed, not owned: providers must not close it. Providers must read through
 * bounded snapshot APIs and must not materialize an entire large document merely to resolve a
 * viewport or requested range. A provider may return enclosing symbols whose ranges extend beyond
 * [requestedRange], but every returned range must remain inside the snapshot's document bounds.
 */
data class SymbolResolutionRequest(
  val snapshot: DocumentSnapshot,
  val language: LanguageDescriptor,
  val requestedRange: TextRange? = null,
  val maxSymbols: Int = DEFAULT_MAX_SYMBOLS,
  val includeChildren: Boolean = true,
) {
  init {
    require(snapshot.byteLength >= 0L) { "Snapshot byte length must not be negative" }
    require(maxSymbols > 0) { "maxSymbols must be greater than zero" }
    requestedRange?.let {
      require(it.end.byteOffset <= snapshot.byteLength) {
        "Requested symbol range exceeds the snapshot document length"
      }
    }
  }

  companion object {
    const val DEFAULT_MAX_SYMBOLS = 100_000
  }
}

enum class SymbolResolutionCompleteness {
  /** The provider completed the requested symbol scope. */
  COMPLETE,

  /** The provider returned a valid subset because the parser/index has partial coverage. */
  PARTIAL,

  /** The result was deliberately bounded by maxSymbols or another declared output budget. */
  TRUNCATED,
}

/** A symbol result tied to the exact immutable document version that was analyzed. */
class SymbolResolutionResult(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val providerId: String,
  symbols: List<DocumentSymbol>,
  val completeness: SymbolResolutionCompleteness,
) {
  /** Deep immutable copy; callers cannot mutate the published outline through provider lists. */
  val symbols: List<DocumentSymbol> = immutableSymbols(symbols)

  init {
    require(providerId.isNotBlank())
  }

  private companion object {
    fun immutableSymbols(input: List<DocumentSymbol>): List<DocumentSymbol> {
      val copies = IdentityHashMap<DocumentSymbol, DocumentSymbol>()
      val visiting = Collections.newSetFromMap(
        IdentityHashMap<DocumentSymbol, Boolean>(),
      )
      val pending = ArrayDeque<Pair<DocumentSymbol, Boolean>>()
      input.forEach { pending.addLast(it to false) }

      // Iterative post-order copy avoids stack overflow on deeply nested or adversarial syntax
      // trees. Identity-based cycle detection rejects malformed provider output.
      while (pending.isNotEmpty()) {
        val (symbol, expanded) = pending.removeLast()
        if (!expanded) {
          require(visiting.add(symbol)) { "Symbol provider returned a cyclic symbol tree" }
          pending.addLast(symbol to true)
          symbol.children.forEach { child -> pending.addLast(child to false) }
        } else {
          visiting.remove(symbol)
          val children = symbol.children.map { child ->
            copies[child] ?: error("Symbol child was not copied before its parent")
          }
          copies[symbol] = symbol.copy(
            children = Collections.unmodifiableList(children),
          )
        }
      }

      return Collections.unmodifiableList(input.map { symbol ->
        copies[symbol] ?: error("Root symbol was not copied")
      })
    }
  }
}

/**
 * Base contract failure raised when a symbol result cannot be associated with its request.
 */
open class SymbolResolutionContractException(message: String) : IllegalArgumentException(message)

/**
 * The resolver returned symbols computed for a different document identity or version.
 *
 * Stale results are never silently relabeled or treated as an empty result. Callers must discard
 * the result and schedule a new resolution against the current snapshot.
 */
class StaleSymbolResolutionException(
  val expectedDocumentId: DocumentId,
  val actualDocumentId: DocumentId,
  val expectedVersion: DocumentVersion,
  val actualVersion: DocumentVersion,
) : SymbolResolutionContractException(
  "Stale symbol result: expected $expectedDocumentId@$expectedVersion, " +
    "received $actualDocumentId@$actualVersion",
)

/**
 * Verifies the result against the exact snapshot and request that produced it.
 *
 * Validation is iterative so deeply nested symbol trees cannot exhaust the call stack. Every
 * symbol range must be within the snapshot, every child must be contained by its parent, and the
 * result must respect the request's symbol-count and child-inclusion limits.
 */
fun SymbolResolutionResult.validateAgainst(request: SymbolResolutionRequest) {
  val snapshot = request.snapshot
  if (documentId != snapshot.documentId || documentVersion != snapshot.version) {
    throw StaleSymbolResolutionException(
      expectedDocumentId = snapshot.documentId,
      actualDocumentId = documentId,
      expectedVersion = snapshot.version,
      actualVersion = documentVersion,
    )
  }
  if (symbols.size > request.maxSymbols) {
    throw SymbolResolutionContractException(
      "Symbol result contains ${symbols.size} roots; request limit is ${request.maxSymbols}",
    )
  }

  data class PendingSymbol(val symbol: DocumentSymbol, val parentRange: TextRange?)
  val pending = ArrayDeque<PendingSymbol>()
  symbols.forEach { pending.addLast(PendingSymbol(it, null)) }
  val visited = Collections.newSetFromMap(IdentityHashMap<DocumentSymbol, Boolean>())
  var symbolCount = 0

  while (pending.isNotEmpty()) {
    val (symbol, parentRange) = pending.removeLast()
    symbolCount++
    if (symbolCount > request.maxSymbols) {
      throw SymbolResolutionContractException(
        "Symbol result exceeds request limit of ${request.maxSymbols} symbols",
      )
    }
    if (!visited.add(symbol)) {
      throw SymbolResolutionContractException(
        "Symbol result contains a cyclic or multiply-parented symbol graph",
      )
    }

    val range = symbol.range
    if (range.end.byteOffset > snapshot.byteLength) {
      throw SymbolResolutionContractException(
        "Symbol '${symbol.name}' range exceeds snapshot length ${snapshot.byteLength}",
      )
    }
    parentRange?.let { parent ->
      if (range.start.byteOffset < parent.start.byteOffset ||
        range.end.byteOffset > parent.end.byteOffset
      ) {
        throw SymbolResolutionContractException(
          "Child symbol '${symbol.name}' range is outside its parent range",
        )
      }
    }
    if (!request.includeChildren && symbol.children.isNotEmpty()) {
      throw SymbolResolutionContractException(
        "Request disabled child symbols but '${symbol.name}' contains children",
      )
    }
    symbol.children.forEach { child ->
      pending.addLast(PendingSymbol(child, range))
    }
  }
}

/**
 * Resolves and validates a result against the exact request snapshot.
 *
 * A null result means no provider/result was available. A stale or malformed non-null result
 * throws [StaleSymbolResolutionException] or [SymbolResolutionContractException] and is never
 * converted to an empty outline.
 */
suspend fun DocumentSymbolResolver.resolveValidated(
  request: SymbolResolutionRequest,
): SymbolResolutionResult? = resolve(request)?.also { it.validateAgainst(request) }

/**
 * Pluggable local document-symbol provider.
 *
 * Implementations normally live in editor-analysis and adapt Tree-sitter/ATS or compiler-backed
 * language facts to the editor-api DocumentSymbol model. They must preserve source ranges, honor
 * coroutine cancellation, avoid blocking the caller's dispatcher, and return the input snapshot's
 * document ID/version. The host rejects stale results before publishing them.
 */
interface DocumentSymbolProvider : AutoCloseable {
  val id: String
  /** Higher values are selected before lower-priority providers for the same language. */
  val priority: Int get() = 0
  val supportedLanguages: Set<LanguageId>

  fun supports(language: LanguageDescriptor): Boolean =
    language.id in supportedLanguages

  suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult

  /** Releases parser pools, indexes and other provider-owned resources. */
  override fun close()
}

/**
 * Host-facing symbol resolution boundary. Implementations select providers by language and
 * capability, enforce result budgets, and reject results from stale document versions. Consumers
 * that need a checked boundary can call [resolveValidated], which validates identity, version,
 * bounds, hierarchy and request limits before returning a result.
 */
interface DocumentSymbolResolver : AutoCloseable {
  suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult?

  override fun close()
}
