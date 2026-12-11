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

/** Declares the language operations a [LanguageSession] can actually service. */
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
) {
  init {
    require(!completionResolve || codeCompletion) {
      "Completion resolve requires code completion capability"
    }
    require(!codeActionResolve || codeActions) {
      "Code action resolve requires code actions capability"
    }
    require(!prepareRename || rename) {
      "Prepare rename requires rename capability"
    }
  }
}

data class VersionedRange(
  val documentVersion: DocumentVersion,
  val range: TextRange,
)

/** Stable capability identifiers shared by language sessions and feature dispatchers. */
enum class LanguageFeature {
  SYNTAX_HIGHLIGHTING, INCREMENTAL_PARSING, CODE_COMPLETION, COMPLETION_RESOLVE,
  SIGNATURE_HELP, HOVER, DOCUMENT_HIGHLIGHTS, SELECTION_RANGES, DIAGNOSTICS,
  DOCUMENT_SYMBOLS, FOLDING_RANGES, FORMATTING, FORMAT_ON_TYPE, CODE_ACTIONS,
  CODE_ACTION_RESOLVE, SEMANTIC_TOKENS, INLAY_HINTS, CODE_LENS, QUICK_FIXES,
  DEFINITION, DECLARATION, REFERENCES, IMPLEMENTATIONS, WORKSPACE_SYMBOLS, RENAME, PREPARE_RENAME,
}

/** Returns whether this session explicitly advertises [feature]. */
fun LanguageCapabilities.supports(feature: LanguageFeature): Boolean = when (feature) {
  LanguageFeature.SYNTAX_HIGHLIGHTING -> syntaxHighlighting
  LanguageFeature.INCREMENTAL_PARSING -> incrementalParsing
  LanguageFeature.CODE_COMPLETION -> codeCompletion
  LanguageFeature.COMPLETION_RESOLVE -> completionResolve
  LanguageFeature.SIGNATURE_HELP -> signatureHelp
  LanguageFeature.HOVER -> hover
  LanguageFeature.DOCUMENT_HIGHLIGHTS -> documentHighlights
  LanguageFeature.SELECTION_RANGES -> selectionRanges
  LanguageFeature.DIAGNOSTICS -> diagnostics
  LanguageFeature.DOCUMENT_SYMBOLS -> documentSymbols
  LanguageFeature.FOLDING_RANGES -> foldingRanges
  LanguageFeature.FORMATTING -> formatting
  LanguageFeature.FORMAT_ON_TYPE -> formatOnType
  LanguageFeature.CODE_ACTIONS -> codeActions
  LanguageFeature.CODE_ACTION_RESOLVE -> codeActionResolve
  LanguageFeature.SEMANTIC_TOKENS -> semanticTokens
  LanguageFeature.INLAY_HINTS -> inlayHints
  LanguageFeature.CODE_LENS -> codeLens
  LanguageFeature.QUICK_FIXES -> quickFixes
  LanguageFeature.DEFINITION -> definition
  LanguageFeature.DECLARATION -> declaration
  LanguageFeature.REFERENCES -> references
  LanguageFeature.IMPLEMENTATIONS -> implementations
  LanguageFeature.WORKSPACE_SYMBOLS -> workspaceSymbols
  LanguageFeature.RENAME -> rename
  LanguageFeature.PREPARE_RENAME -> prepareRename
}

open class LanguageFeatureException(
  val languageId: LanguageId,
  val feature: LanguageFeature,
  message: String,
) : IllegalStateException(message)

class LanguageFeatureUnavailableException(
  languageId: LanguageId,
  feature: LanguageFeature,
) : LanguageFeatureException(
  languageId,
  feature,
  "Language feature $feature is unavailable for ${languageId.value}",
)

class LanguageFeatureNotImplementedException(
  languageId: LanguageId,
  feature: LanguageFeature,
) : LanguageFeatureException(
  languageId,
  feature,
  "Language feature $feature is advertised but not implemented for ${languageId.value}",
)

class LanguageCapabilityContractException(message: String) : IllegalStateException(message)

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

/**
 * Completion proposal with stable, caller-independent edit and command payloads.
 *
 * All collection fields are defensive, unmodifiable snapshots. The former data-class value
 * operations are retained for source compatibility.
 */
class CompletionItem(
  val label: String,
  val insertText: String = label,
  val detail: String? = null,
  val documentation: String? = null,
  val sortText: String? = null,
  val filterText: String? = null,
  val kind: CompletionKind = CompletionKind.TEXT,
  val replaceRange: TextRange? = null,
  additionalTextEdits: List<TextEditProposal> = emptyList(),
  commitCharacters: List<String> = emptyList(),
  val insertTextFormat: CompletionInsertTextFormat = CompletionInsertTextFormat.PLAIN_TEXT,
  val isPreselected: Boolean = false,
  val isDeprecated: Boolean = false,
  val commandId: String? = null,
  commandArguments: List<String> = emptyList(),
) {
  val additionalTextEdits: List<TextEditProposal> = Collections.unmodifiableList(additionalTextEdits.toList())
  val commitCharacters: List<String> = Collections.unmodifiableList(commitCharacters.toList())
  val commandArguments: List<String> = Collections.unmodifiableList(commandArguments.toList())

  init {
    require(label.isNotEmpty())
    require(this.commitCharacters.none { it.isEmpty() })
  }

  operator fun component1(): String = label
  operator fun component2(): String = insertText
  operator fun component3(): String? = detail
  operator fun component4(): String? = documentation
  operator fun component5(): String? = sortText
  operator fun component6(): String? = filterText
  operator fun component7(): CompletionKind = kind
  operator fun component8(): TextRange? = replaceRange
  operator fun component9(): List<TextEditProposal> = additionalTextEdits
  operator fun component10(): List<String> = commitCharacters
  operator fun component11(): CompletionInsertTextFormat = insertTextFormat
  operator fun component12(): Boolean = isPreselected
  operator fun component13(): Boolean = isDeprecated
  operator fun component14(): String? = commandId
  operator fun component15(): List<String> = commandArguments

  fun copy(
    label: String = this.label,
    insertText: String = this.insertText,
    detail: String? = this.detail,
    documentation: String? = this.documentation,
    sortText: String? = this.sortText,
    filterText: String? = this.filterText,
    kind: CompletionKind = this.kind,
    replaceRange: TextRange? = this.replaceRange,
    additionalTextEdits: List<TextEditProposal> = this.additionalTextEdits,
    commitCharacters: List<String> = this.commitCharacters,
    insertTextFormat: CompletionInsertTextFormat = this.insertTextFormat,
    isPreselected: Boolean = this.isPreselected,
    isDeprecated: Boolean = this.isDeprecated,
    commandId: String? = this.commandId,
    commandArguments: List<String> = this.commandArguments,
  ): CompletionItem = CompletionItem(
    label, insertText, detail, documentation, sortText, filterText, kind, replaceRange,
    additionalTextEdits, commitCharacters, insertTextFormat, isPreselected, isDeprecated,
    commandId, commandArguments,
  )

  override fun equals(other: Any?): Boolean =
    other is CompletionItem &&
      label == other.label && insertText == other.insertText && detail == other.detail &&
      documentation == other.documentation && sortText == other.sortText && filterText == other.filterText &&
      kind == other.kind && replaceRange == other.replaceRange &&
      additionalTextEdits == other.additionalTextEdits && commitCharacters == other.commitCharacters &&
      insertTextFormat == other.insertTextFormat && isPreselected == other.isPreselected &&
      isDeprecated == other.isDeprecated && commandId == other.commandId &&
      commandArguments == other.commandArguments

  override fun hashCode(): Int {
    var result = label.hashCode()
    result = 31 * result + insertText.hashCode()
    result = 31 * result + (detail?.hashCode() ?: 0)
    result = 31 * result + (documentation?.hashCode() ?: 0)
    result = 31 * result + (sortText?.hashCode() ?: 0)
    result = 31 * result + (filterText?.hashCode() ?: 0)
    result = 31 * result + kind.hashCode()
    result = 31 * result + (replaceRange?.hashCode() ?: 0)
    result = 31 * result + additionalTextEdits.hashCode()
    result = 31 * result + commitCharacters.hashCode()
    result = 31 * result + insertTextFormat.hashCode()
    result = 31 * result + isPreselected.hashCode()
    result = 31 * result + isDeprecated.hashCode()
    result = 31 * result + (commandId?.hashCode() ?: 0)
    result = 31 * result + commandArguments.hashCode()
    return result
  }

  override fun toString(): String =
    "CompletionItem(label=$label, insertText=$insertText, detail=$detail, documentation=$documentation, " +
      "sortText=$sortText, filterText=$filterText, kind=$kind, replaceRange=$replaceRange, " +
      "additionalTextEdits=$additionalTextEdits, commitCharacters=$commitCharacters, " +
      "insertTextFormat=$insertTextFormat, isPreselected=$isPreselected, isDeprecated=$isDeprecated, " +
      "commandId=$commandId, commandArguments=$commandArguments)"
}

enum class CompletionKind {
  TEXT, METHOD, FUNCTION, CONSTRUCTOR, FIELD, VARIABLE, CLASS, INTERFACE,
  MODULE, PROPERTY, KEYWORD, SNIPPET, FILE, CONSTANT, ENUM, OPERATOR,
}

/**
 * Version/range-scoped diagnostic payload.
 *
 * Tags and related information are immutable snapshots. Related-information entries are
 * immutable values, so the list snapshot is sufficient to prevent post-publication drift.
 */
class Diagnostic(
  val range: TextRange,
  val message: String,
  val severity: DiagnosticSeverity,
  val source: String? = null,
  val code: String? = null,
  tags: Set<String> = emptySet(),
  relatedInformation: List<DiagnosticRelatedInformation> = emptyList(),
  val codeDescriptionUri: String? = null,
) {
  val tags: Set<String> = Collections.unmodifiableSet(LinkedHashSet(tags))
  val relatedInformation: List<DiagnosticRelatedInformation> =
    Collections.unmodifiableList(relatedInformation.toList())

  init { require(message.isNotEmpty()) }

  operator fun component1(): TextRange = range
  operator fun component2(): String = message
  operator fun component3(): DiagnosticSeverity = severity
  operator fun component4(): String? = source
  operator fun component5(): String? = code
  operator fun component6(): Set<String> = tags
  operator fun component7(): List<DiagnosticRelatedInformation> = relatedInformation
  operator fun component8(): String? = codeDescriptionUri

  fun copy(
    range: TextRange = this.range,
    message: String = this.message,
    severity: DiagnosticSeverity = this.severity,
    source: String? = this.source,
    code: String? = this.code,
    tags: Set<String> = this.tags,
    relatedInformation: List<DiagnosticRelatedInformation> = this.relatedInformation,
    codeDescriptionUri: String? = this.codeDescriptionUri,
  ): Diagnostic = Diagnostic(
    range, message, severity, source, code, tags, relatedInformation, codeDescriptionUri,
  )

  override fun equals(other: Any?): Boolean =
    other is Diagnostic && range == other.range && message == other.message &&
      severity == other.severity && source == other.source && code == other.code &&
      tags == other.tags && relatedInformation == other.relatedInformation &&
      codeDescriptionUri == other.codeDescriptionUri

  override fun hashCode(): Int {
    var result = range.hashCode()
    result = 31 * result + message.hashCode()
    result = 31 * result + severity.hashCode()
    result = 31 * result + (source?.hashCode() ?: 0)
    result = 31 * result + (code?.hashCode() ?: 0)
    result = 31 * result + tags.hashCode()
    result = 31 * result + relatedInformation.hashCode()
    result = 31 * result + (codeDescriptionUri?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "Diagnostic(range=$range, message=$message, severity=$severity, source=$source, code=$code, " +
      "tags=$tags, relatedInformation=$relatedInformation, codeDescriptionUri=$codeDescriptionUri)"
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

/**
 * A code action with immutable edit and diagnostic snapshots.
 *
 * The diagnostics list contains immutable [Diagnostic] values, so copying the outer list also
 * closes the nested mutable-collection ownership path.
 */
class CodeAction(
  val title: String,
  val kind: String? = null,
  edits: List<TextEditProposal> = emptyList(),
  val commandId: String? = null,
  val isPreferred: Boolean = false,
  diagnostics: List<Diagnostic> = emptyList(),
  val disabledReason: String? = null,
) {
  val edits: List<TextEditProposal> = Collections.unmodifiableList(edits.toList())
  val diagnostics: List<Diagnostic> = Collections.unmodifiableList(diagnostics.toList())

  init { require(title.isNotEmpty()) }

  operator fun component1(): String = title
  operator fun component2(): String? = kind
  operator fun component3(): List<TextEditProposal> = edits
  operator fun component4(): String? = commandId
  operator fun component5(): Boolean = isPreferred
  operator fun component6(): List<Diagnostic> = diagnostics
  operator fun component7(): String? = disabledReason

  fun copy(
    title: String = this.title,
    kind: String? = this.kind,
    edits: List<TextEditProposal> = this.edits,
    commandId: String? = this.commandId,
    isPreferred: Boolean = this.isPreferred,
    diagnostics: List<Diagnostic> = this.diagnostics,
    disabledReason: String? = this.disabledReason,
  ): CodeAction = CodeAction(title, kind, edits, commandId, isPreferred, diagnostics, disabledReason)

  override fun equals(other: Any?): Boolean =
    other is CodeAction && title == other.title && kind == other.kind && edits == other.edits &&
      commandId == other.commandId && isPreferred == other.isPreferred &&
      diagnostics == other.diagnostics && disabledReason == other.disabledReason

  override fun hashCode(): Int {
    var result = title.hashCode()
    result = 31 * result + (kind?.hashCode() ?: 0)
    result = 31 * result + edits.hashCode()
    result = 31 * result + (commandId?.hashCode() ?: 0)
    result = 31 * result + isPreferred.hashCode()
    result = 31 * result + diagnostics.hashCode()
    result = 31 * result + (disabledReason?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    "CodeAction(title=$title, kind=$kind, edits=$edits, commandId=$commandId, " +
      "isPreferred=$isPreferred, diagnostics=$diagnostics, disabledReason=$disabledReason)"
}

/**
 * A language-scoped feature session. Empty collections and null values are successful empty
 * results, never an encoding of unsupported capability. Implementations advertise support
 * through [capabilities] and override the corresponding operation. An inherited default method
 * throws [LanguageFeatureUnavailableException] when the feature is not advertised, or
 * [LanguageFeatureNotImplementedException] when it is advertised but not implemented.
 *
 * Every asynchronous operation is evaluated against the supplied [DocumentVersion]. Implementors
 * must not return results computed from another document version. The host validates that version
 * against its authoritative document snapshot before publishing or applying a result.
 */
interface LanguageSession : AutoCloseable {
  val descriptor: LanguageDescriptor
  val capabilities: LanguageCapabilities

  /**
   * Local syntax highlighting provider, normally the Windbell TSH adapter. Capability and provider
   * presence must agree. The provider must report support for [descriptor].
   */
  val syntaxHighlightProvider: SyntaxHighlightProvider? get() = null

  suspend fun complete(offset: TextOffset, prefix: String, version: DocumentVersion): List<CompletionItem> =
    missing(LanguageFeature.CODE_COMPLETION)
  suspend fun completeList(offset: TextOffset, prefix: String, version: DocumentVersion): CompletionList =
    CompletionList(complete(offset, prefix, version))
  suspend fun resolveCompletion(item: CompletionItem, version: DocumentVersion): CompletionItem =
    missing(LanguageFeature.COMPLETION_RESOLVE)
  suspend fun hover(offset: TextOffset, version: DocumentVersion): HoverInformation? = missing(LanguageFeature.HOVER)
  suspend fun signatureHelp(offset: TextOffset, context: SignatureHelpContext, version: DocumentVersion): SignatureHelp? =
    missing(LanguageFeature.SIGNATURE_HELP)
  suspend fun documentHighlights(offset: TextOffset, version: DocumentVersion): List<DocumentHighlight> =
    missing(LanguageFeature.DOCUMENT_HIGHLIGHTS)
  suspend fun selectionRanges(offsets: List<TextOffset>, version: DocumentVersion): List<SelectionRange> =
    missing(LanguageFeature.SELECTION_RANGES)
  suspend fun diagnostics(version: DocumentVersion): List<Diagnostic> = missing(LanguageFeature.DIAGNOSTICS)
  suspend fun documentSymbols(version: DocumentVersion): List<DocumentSymbol> = missing(LanguageFeature.DOCUMENT_SYMBOLS)
  suspend fun foldingRanges(version: DocumentVersion): List<FoldingRange> = missing(LanguageFeature.FOLDING_RANGES)
  suspend fun format(range: TextRange? = null, version: DocumentVersion): List<TextEditProposal> =
    missing(LanguageFeature.FORMATTING)
  suspend fun formatOnType(offset: TextOffset, triggerCharacter: String, version: DocumentVersion): List<TextEditProposal> =
    missing(LanguageFeature.FORMAT_ON_TYPE)
  suspend fun codeActions(range: TextRange, version: DocumentVersion): List<CodeAction> = missing(LanguageFeature.CODE_ACTIONS)
  suspend fun resolveCodeAction(action: CodeAction, version: DocumentVersion): CodeAction =
    missing(LanguageFeature.CODE_ACTION_RESOLVE)
  suspend fun prepareRename(offset: TextOffset, version: DocumentVersion): RenamePreparation? =
    missing(LanguageFeature.PREPARE_RENAME)
  suspend fun rename(offset: TextOffset, newName: String, version: DocumentVersion):
    com.zerostudio.idea.editor.api.features.WorkspaceEdit? = missing(LanguageFeature.RENAME)
}

/**
 * Validates the capability/provider relationship that can be checked at this API boundary.
 * Method override presence is enforced by throwing interface defaults when a declared feature
 * is invoked; this check does not claim to introspect arbitrary implementation methods.
 */
fun LanguageSession.validateCapabilityContract() {
  val provider = syntaxHighlightProvider
  if (capabilities.syntaxHighlighting != (provider != null)) {
    throw LanguageCapabilityContractException(
      "Language ${descriptor.id.value} must advertise syntaxHighlighting exactly when a local provider is attached",
    )
  }
  if (provider != null) {
    if (provider.providerId.isBlank()) {
      throw LanguageCapabilityContractException("Syntax provider ID must not be blank")
    }
    if (!provider.supports(descriptor)) {
      throw LanguageCapabilityContractException(
        "Syntax provider ${provider.providerId} does not support language ${descriptor.id.value}",
      )
    }
  }
}

private fun LanguageSession.missing(feature: LanguageFeature): Nothing {
  if (!capabilities.supports(feature)) {
    throw LanguageFeatureUnavailableException(descriptor.id, feature)
  }
  throw LanguageFeatureNotImplementedException(descriptor.id, feature)
}
