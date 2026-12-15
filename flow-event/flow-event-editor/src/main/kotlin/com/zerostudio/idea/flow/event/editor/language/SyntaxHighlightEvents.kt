package com.zerostudio.idea.flow.event.editor.language

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public data class HighlightInvalidated(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val range: TextByteRange,
) : EditorLanguageEvent

public data class HighlightBatchCommitted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val range: TextByteRange,
  public val tokenCount: Int,
  public val isFinalBatch: Boolean,
) : EditorLanguageEvent {
  init { require(tokenCount >= 0) }
}
