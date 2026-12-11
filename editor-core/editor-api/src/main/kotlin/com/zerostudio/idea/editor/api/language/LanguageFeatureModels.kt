package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

private fun <T> immutableList(values: List<T>): List<T> =
  Collections.unmodifiableList(values.toList())

enum class MarkupKind { PLAINTEXT, MARKDOWN }

data class MarkupContent(
  val value: String,
  val kind: MarkupKind = MarkupKind.PLAINTEXT,
)

/** Hover contents are an immutable ordered snapshot. */
class HoverInformation(
  contents: List<MarkupContent>,
  val range: TextRange? = null,
) {
  val contents: List<MarkupContent> = immutableList(contents)

  init { require(this.contents.isNotEmpty()) }

  operator fun component1(): List<MarkupContent> = contents
  operator fun component2(): TextRange? = range

  fun copy(
    contents: List<MarkupContent> = this.contents,
    range: TextRange? = this.range,
  ): HoverInformation = HoverInformation(contents, range)

  override fun equals(other: Any?): Boolean =
    other is HoverInformation && contents == other.contents && range == other.range

  override fun hashCode(): Int = 31 * contents.hashCode() + (range?.hashCode() ?: 0)

  override fun toString(): String = "HoverInformation(contents=$contents, range=$range)"
}

enum class SignatureTriggerKind { INVOKED, CHARACTER, CONTENT_CHANGE }

data class SignatureHelpContext(
  val triggerKind: SignatureTriggerKind,
  val triggerCharacter: String? = null,
  val isRetrigger: Boolean = false,
) {
  init {
    require(triggerKind == SignatureTriggerKind.CHARACTER && !triggerCharacter.isNullOrEmpty() ||
      triggerKind != SignatureTriggerKind.CHARACTER && triggerCharacter == null)
  }
}

data class ParameterInformation(
  val label: String,
  val documentation: MarkupContent? = null,
) {
  init { require(label.isNotEmpty()) }
}

/** Signature parameter list is copied and immutable after publication. */
class SignatureInformation(
  val label: String,
  val documentation: MarkupContent? = null,
  parameters: List<ParameterInformation> = emptyList(),
  val activeParameter: Int? = null,
) {
  val parameters: List<ParameterInformation> = immutableList(parameters)

  init {
    require(label.isNotEmpty())
    require(activeParameter == null || activeParameter in this.parameters.indices)
  }

  operator fun component1(): String = label
  operator fun component2(): MarkupContent? = documentation
  operator fun component3(): List<ParameterInformation> = parameters
  operator fun component4(): Int? = activeParameter

  fun copy(
    label: String = this.label,
    documentation: MarkupContent? = this.documentation,
    parameters: List<ParameterInformation> = this.parameters,
    activeParameter: Int? = this.activeParameter,
  ): SignatureInformation = SignatureInformation(label, documentation, parameters, activeParameter)

  override fun equals(other: Any?): Boolean =
    other is SignatureInformation && label == other.label && documentation == other.documentation &&
      parameters == other.parameters && activeParameter == other.activeParameter

  override fun hashCode(): Int {
    var result = label.hashCode()
    result = 31 * result + (documentation?.hashCode() ?: 0)
    result = 31 * result + parameters.hashCode()
    result = 31 * result + (activeParameter ?: 0)
    return result
  }

  override fun toString(): String =
    "SignatureInformation(label=$label, documentation=$documentation, parameters=$parameters, " +
      "activeParameter=$activeParameter)"
}

/** Signature help publishes an immutable signature tree and validates active indices. */
class SignatureHelp(
  signatures: List<SignatureInformation>,
  val activeSignature: Int = 0,
  val activeParameter: Int? = null,
) {
  val signatures: List<SignatureInformation> = immutableList(signatures)

  init {
    require(this.signatures.isNotEmpty())
    require(activeSignature in this.signatures.indices)
    require(activeParameter == null || activeParameter in this.signatures[activeSignature].parameters.indices)
  }

  operator fun component1(): List<SignatureInformation> = signatures
  operator fun component2(): Int = activeSignature
  operator fun component3(): Int? = activeParameter

  fun copy(
    signatures: List<SignatureInformation> = this.signatures,
    activeSignature: Int = this.activeSignature,
    activeParameter: Int? = this.activeParameter,
  ): SignatureHelp = SignatureHelp(signatures, activeSignature, activeParameter)

  override fun equals(other: Any?): Boolean =
    other is SignatureHelp && signatures == other.signatures &&
      activeSignature == other.activeSignature && activeParameter == other.activeParameter

  override fun hashCode(): Int {
    var result = signatures.hashCode()
    result = 31 * result + activeSignature
    result = 31 * result + (activeParameter ?: 0)
    return result
  }

  override fun toString(): String =
    "SignatureHelp(signatures=$signatures, activeSignature=$activeSignature, activeParameter=$activeParameter)"
}

enum class DocumentHighlightKind { TEXT, READ, WRITE }

data class DocumentHighlight(
  val range: TextRange,
  val kind: DocumentHighlightKind = DocumentHighlightKind.TEXT,
)

data class SelectionRange(
  val range: TextRange,
  val parent: SelectionRange? = null,
)

data class RenamePreparation(
  val range: TextRange,
  val placeholder: String,
) {
  init { require(placeholder.isNotEmpty()) }
}

/** Completion results retain an immutable snapshot of the provider's item ordering. */
class CompletionList(
  items: List<CompletionItem>,
  val isIncomplete: Boolean = false,
) {
  val items: List<CompletionItem> = immutableList(items)

  operator fun component1(): List<CompletionItem> = items
  operator fun component2(): Boolean = isIncomplete

  fun copy(
    items: List<CompletionItem> = this.items,
    isIncomplete: Boolean = this.isIncomplete,
  ): CompletionList = CompletionList(items, isIncomplete)

  override fun equals(other: Any?): Boolean =
    other is CompletionList && items == other.items && isIncomplete == other.isIncomplete

  override fun hashCode(): Int = 31 * items.hashCode() + isIncomplete.hashCode()

  override fun toString(): String = "CompletionList(items=$items, isIncomplete=$isIncomplete)"
}
