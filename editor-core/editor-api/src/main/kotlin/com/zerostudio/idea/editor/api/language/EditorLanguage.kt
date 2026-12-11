package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.model.TextOffset
import java.util.Collections
import java.util.LinkedHashSet

private fun immutableStringSet(values: Set<String>): Set<String> =
  Collections.unmodifiableSet(LinkedHashSet(values))

@JvmInline
value class LanguageId(val value: String) {
  init { require(value.isNotBlank()) }
}

/**
 * Stable language identity and discovery metadata.
 *
 * Extension, MIME-type and alias sets are defensively copied and exposed as unmodifiable
 * snapshots. The class preserves the former data-class component/copy/value semantics.
 */
class LanguageDescriptor(
  val id: LanguageId,
  val displayName: String,
  fileExtensions: Set<String> = emptySet(),
  mimeTypes: Set<String> = emptySet(),
  aliases: Set<String> = emptySet(),
) {
  val fileExtensions: Set<String> = immutableStringSet(fileExtensions)
  val mimeTypes: Set<String> = immutableStringSet(mimeTypes)
  val aliases: Set<String> = immutableStringSet(aliases)

  init {
    require(displayName.isNotBlank())
    require(this.fileExtensions.none { it.isBlank() })
    require(this.mimeTypes.none { it.isBlank() })
    require(this.aliases.none { it.isBlank() })
  }

  operator fun component1(): LanguageId = id
  operator fun component2(): String = displayName
  operator fun component3(): Set<String> = fileExtensions
  operator fun component4(): Set<String> = mimeTypes
  operator fun component5(): Set<String> = aliases

  fun copy(
    id: LanguageId = this.id,
    displayName: String = this.displayName,
    fileExtensions: Set<String> = this.fileExtensions,
    mimeTypes: Set<String> = this.mimeTypes,
    aliases: Set<String> = this.aliases,
  ): LanguageDescriptor = LanguageDescriptor(id, displayName, fileExtensions, mimeTypes, aliases)

  override fun equals(other: Any?): Boolean =
    other is LanguageDescriptor &&
      id == other.id &&
      displayName == other.displayName &&
      fileExtensions == other.fileExtensions &&
      mimeTypes == other.mimeTypes &&
      aliases == other.aliases

  override fun hashCode(): Int {
    var result = id.hashCode()
    result = 31 * result + displayName.hashCode()
    result = 31 * result + fileExtensions.hashCode()
    result = 31 * result + mimeTypes.hashCode()
    result = 31 * result + aliases.hashCode()
    return result
  }

  override fun toString(): String =
    "LanguageDescriptor(id=$id, displayName=$displayName, fileExtensions=$fileExtensions, " +
      "mimeTypes=$mimeTypes, aliases=$aliases)"
}

data class LanguageCapabilities(
  /** True only when a local SyntaxHighlightProvider is attached. */
  val syntaxHighlighting: Boolean = false,
  val incrementalParsing: Boolean = false,
  val codeCompletion: Boolean = false,
  val completionResolve: Boolean = false,
  val signatureHelp: Boolean = false,
  val hover: Boolean = false,
  val documentHighlights: Boolean = false,
  val selectionRanges: Boolean = false,
  val diagnostics: Boolean = false,
  val documentSymbols: Boolean = false,
  val foldingRanges: Boolean = false,
  val formatting: Boolean = false,
  val formatOnType: Boolean = false,
  val codeActions: Boolean = false,
  val codeActionResolve: Boolean = false,
  val semanticTokens: Boolean = false,
  val inlayHints: Boolean = false,
  val codeLens: Boolean = false,
  val quickFixes: Boolean = false,
  val definition: Boolean = false,
  val declaration: Boolean = false,
  val references: Boolean = false,
  val implementations: Boolean = false,
  val workspaceSymbols: Boolean = false,
  val rename: Boolean = false,
  val prepareRename: Boolean = false,
)

data class VersionedRange(
  val documentVersion: DocumentVersion,
  val range: TextRange,
)

/**
 * One syntax token emitted by a language provider.
 *
 * Modifiers are copied at construction and exposed as an unmodifiable snapshot so a provider
 * cannot mutate a token after it has been published to rendering or analysis consumers.
 */
class SyntaxToken(
  val range: TextRange,
  val scope: String,
  modifiers: Set<String> = emptySet(),
) {
  val modifiers: Set<String> = immutableStringSet(modifiers)

  init { require(scope.isNotBlank()) }

  operator fun component1(): TextRange = range
  operator fun component2(): String = scope
  operator fun component3(): Set<String> = modifiers

  fun copy(
    range: TextRange = this.range,
    scope: String = this.scope,
    modifiers: Set<String> = this.modifiers,
  ): SyntaxToken = SyntaxToken(range, scope, modifiers)

  override fun equals(other: Any?): Boolean =
    other is SyntaxToken && range == other.range && scope == other.scope && modifiers == other.modifiers

  override fun hashCode(): Int {
    var result = range.hashCode()
    result = 31 * result + scope.hashCode()
    result = 31 * result + modifiers.hashCode()
    return result
  }

  override fun toString(): String = "SyntaxToken(range=$range, scope=$scope, modifiers=$modifiers)"
}

enum class CompletionInsertTextFormat { PLAIN_TEXT, SNIPPET }

data class CompletionItem(
  val label: String,
  val insertText: String = label,
  val detail: String? = null,
  val documentation: String? = null,
  val sortText: String? = null,
  val filterText: String? = null,
  val kind: CompletionKind = CompletionKind.TEXT,
  val replaceRange: TextRange? = null,
  val additionalTextEdits: List<TextEditProposal> = emptyList(),
  val commitCharacters: List<String> = emptyList(),
  val insertTextFormat: CompletionInsertTextFormat = CompletionInsertTextFormat.PLAIN_TEXT,
  val isPreselected: Boolean = false,
  val isDeprecated: Boolean = false,
  val commandId: String? = null,
  val commandArguments: List<String> = emptyList(),
) {
  init {
    require(label.isNotEmpty())
    require(commitCharacters.none { it.isEmpty() })
  }
}

enum class CompletionKind {
  TEXT, METHOD, FUNCTION, CONSTRUCTOR, FIELD, VARIABLE, CLASS, INTERFACE,
  MODULE, PROPERTY, KEYWORD, SNIPPET, FILE, CONSTANT, ENUM, OPERATOR,
}

data class Diagnostic(
  val range: TextRange,
  val message: String,
  val severity: DiagnosticSeverity,
  val source: String? = null,
  val code: String? = null,
  val tags: Set<String> = emptySet(),
  val relatedInformation: List<DiagnosticRelatedInformation> = emptyList(),
  val codeDescriptionUri: String? = null,
) {
  init { require(message.isNotEmpty()) }
}

data class DiagnosticRelatedInformation(
  val uri: String,
  val range: TextRange,
  val message: String,
)

enum class DiagnosticSeverity { ERROR, WARNING, INFORMATION, HINT }

/**
 * Hierarchical document symbol.
 *
 * Children are copied into an unmodifiable list. Since DocumentSymbol instances are themselves
 * immutable, this also makes the complete child graph stable after publication.
 */
class DocumentSymbol(
  val name: String,
  val kind: SymbolKind,
  val range: TextRange,
  val selectionRange: TextRange,
  children: List<DocumentSymbol> = emptyList(),
  val detail: String? = null,
) {
  val children: List<DocumentSymbol> = Collections.unmodifiableList(children.toList())

  init {
    require(name.isNotBlank())
    require(selectionRange.start.byteOffset >= range.start.byteOffset)
    require(selectionRange.end.byteOffset <= range.end.byteOffset)
  }

  operator fun component1(): String = name
  operator fun component2(): SymbolKind = kind
  operator fun component3(): TextRange = range
  operator fun component4(): TextRange = selectionRange
  operator fun component5(): List<DocumentSymbol> = children
  operator fun component6(): String? = detail

  fun copy(
    name: String = this.name,
    kind: SymbolKind = this.kind,
    range: TextRange = this.range,
    selectionRange: TextRange = this.selectionRange,
    children: List<DocumentSymbol> = this.children,
    detail: String? = this.detail,
  ): DocumentSymbol = DocumentSymbol(name, kind, range, selectionRange, children, detail)

  override fun equals(other: Any?): Boolean =
    other is DocumentSymbol &&
      name == other.name &&
      kind == other.kind &&
      range == other.range &&
      selectionRange == other.selectionRange &&
      children == other.children &&
      detail == other.detail

  override fun hashCode(): Int {
    var result = name.hashCode()
    result = 31 * result + kind.hashCode()
    result = 31 * result + range.hashCode()
    result = 31 * result + selectionRange.hashCode()
    result = 31 * result + children.hashCode()
    result = 31 * result + (detail?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "DocumentSymbol(name=$name, kind=$kind, range=$range, selectionRange=$selectionRange, " +
      "children=$children, detail=$detail)"
}

enum class SymbolKind {
  FILE, MODULE, PACKAGE, NAMESPACE, CLASS, INTERFACE, ENUM, STRUCT,
  METHOD, FUNCTION, CONSTRUCTOR, FIELD, PROPERTY, VARIABLE, CONSTANT,
  ENUM_MEMBER, OPERATOR, TYPE_PARAMETER, REGION,
}

data class FoldingRange(
  val range: TextRange,
  val kind: String? = null,
  val collapsedText: String? = null,
) {
  init { require(!range.isEmpty) }
}

data class TextEditProposal(
  val range: TextRange,
  val newText: String,
)

data class CodeAction(
  val title: String,
  val kind: String? = null,
  val edits: List<TextEditProposal> = emptyList(),
  val commandId: String? = null,
  val isPreferred: Boolean = false,
  val diagnostics: List<Diagnostic> = emptyList(),
  val disabledReason: String? = null,
) {
  init { require(title.isNotEmpty()) }
}

interface LanguageSession : AutoCloseable {
  val descriptor: LanguageDescriptor
  val capabilities: LanguageCapabilities

  /**
   * Local syntax highlighting provider, normally the Windbell TSH adapter.
   * Null means no local syntax provider is attached; it is not an empty tokenizer.
   * When capabilities.syntaxHighlighting is true this property must be non-null.
   */
  val syntaxHighlightProvider: SyntaxHighlightProvider? get() = null
  suspend fun complete(offset: TextOffset, prefix: String, version: DocumentVersion): List<CompletionItem> = emptyList()
  suspend fun completeList(offset: TextOffset, prefix: String, version: DocumentVersion): CompletionList =
    CompletionList(complete(offset, prefix, version))
  suspend fun resolveCompletion(item: CompletionItem, version: DocumentVersion): CompletionItem = item
  suspend fun hover(offset: TextOffset, version: DocumentVersion): HoverInformation? = null
  suspend fun signatureHelp(
    offset: TextOffset,
    context: SignatureHelpContext,
    version: DocumentVersion,
  ): SignatureHelp? = null
  suspend fun documentHighlights(offset: TextOffset, version: DocumentVersion): List<DocumentHighlight> = emptyList()
  suspend fun selectionRanges(offsets: List<TextOffset>, version: DocumentVersion): List<SelectionRange> = emptyList()
  suspend fun diagnostics(version: DocumentVersion): List<Diagnostic> = emptyList()
  suspend fun documentSymbols(version: DocumentVersion): List<DocumentSymbol> = emptyList()
  suspend fun foldingRanges(version: DocumentVersion): List<FoldingRange> = emptyList()
  suspend fun format(range: TextRange? = null, version: DocumentVersion): List<TextEditProposal> = emptyList()
  suspend fun formatOnType(
    offset: TextOffset,
    triggerCharacter: String,
    version: DocumentVersion,
  ): List<TextEditProposal> = emptyList()
  suspend fun codeActions(range: TextRange, version: DocumentVersion): List<CodeAction> = emptyList()
  suspend fun resolveCodeAction(action: CodeAction, version: DocumentVersion): CodeAction = action
  suspend fun prepareRename(offset: TextOffset, version: DocumentVersion): RenamePreparation? = null
  suspend fun rename(
    offset: TextOffset,
    newName: String,
    version: DocumentVersion,
  ): com.zerostudio.idea.editor.api.features.WorkspaceEdit? = null
}
