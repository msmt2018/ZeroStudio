package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

enum class MarkupKind { PLAINTEXT, MARKDOWN }

data class MarkupContent(
  val value: String,
  val kind: MarkupKind = MarkupKind.PLAINTEXT,
)

data class HoverInformation(
  val contents: List<MarkupContent>,
  val range: TextRange? = null,
) {
  init { require(contents.isNotEmpty()) }
}

enum class SignatureTriggerKind { INVOKED, CHARACTER, CONTENT_CHANGE }

data class SignatureHelpContext(
  val triggerKind: SignatureTriggerKind,
  val triggerCharacter: String? = null,
  val isRetrigger: Boolean = false,
) {
  init {
    require(triggerCharacter == null || triggerCharacter.isNotEmpty())
    require(triggerKind == SignatureTriggerKind.CHARACTER || triggerCharacter == null)
  }
}

data class ParameterInformation(
  val label: String,
  val documentation: MarkupContent? = null,
) {
  init { require(label.isNotEmpty()) }
}

data class SignatureInformation(
  val label: String,
  val documentation: MarkupContent? = null,
  val parameters: List<ParameterInformation> = emptyList(),
  val activeParameter: Int? = null,
) {
  init {
    require(label.isNotEmpty())
    require(activeParameter == null || activeParameter in parameters.indices)
  }
}

data class SignatureHelp(
  val signatures: List<SignatureInformation>,
  val activeSignature: Int = 0,
  val activeParameter: Int? = null,
) {
  init {
    require(signatures.isNotEmpty())
    require(activeSignature in signatures.indices)
    require(activeParameter == null || activeParameter >= 0)
  }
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

data class CompletionList(
  val items: List<CompletionItem>,
  val isIncomplete: Boolean = false,
)

data class VersionedLanguageResult<T>(
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val value: T,
)
