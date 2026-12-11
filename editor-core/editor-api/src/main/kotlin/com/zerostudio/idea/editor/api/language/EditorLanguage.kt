package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.model.TextOffset

@JvmInline
value class LanguageId(val value: String) {
  init { require(value.isNotBlank()) }
}

data class LanguageDescriptor(
  val id: LanguageId,
  val displayName: String,
  val fileExtensions: Set<String> = emptySet(),
  val mimeTypes: Set<String> = emptySet(),
  val aliases: Set<String> = emptySet(),
) {
  init {
    require(displayName.isNotBlank())
    require(fileExtensions.none { it.isBlank() })
    require(mimeTypes.none { it.isBlank() })
    require(aliases.none { it.isBlank() })
  }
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

data class SyntaxToken(
  val range: TextRange,
  val scope: String,
  val modifiers: Set<String> = emptySet(),
) {
  init { require(scope.isNotBlank()) }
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

data class DocumentSymbol(
  val name: String,
  val kind: SymbolKind,
  val range: TextRange,
  val selectionRange: TextRange,
  val children: List<DocumentSymbol> = emptyList(),
  val detail: String? = null,
) {
  init {
    require(name.isNotBlank())
    require(selectionRange.start.byteOffset >= range.start.byteOffset)
    require(selectionRange.end.byteOffset <= range.end.byteOffset)
  }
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
