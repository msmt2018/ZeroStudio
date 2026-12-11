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
    require(maxSymbols > 0)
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
 * capability, enforce result budgets, and reject results from stale document versions.
 */
interface DocumentSymbolResolver : AutoCloseable {
  suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult?

  override fun close()
}
