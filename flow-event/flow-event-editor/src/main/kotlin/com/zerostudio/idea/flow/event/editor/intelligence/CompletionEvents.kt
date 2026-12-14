package com.zerostudio.idea.flow.event.editor.intelligence

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision

public data class CompletionRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val replacementStartByte: Long,
  public val replacementEndByte: Long,
) : EditorIntelligenceEvent {
  init {
    require(replacementStartByte >= 0L && replacementEndByte >= replacementStartByte)
  }
}

public data class CompletionReceived(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val itemCount: Int,
) : EditorIntelligenceEvent {
  init { require(itemCount >= 0) }
}

public data class CompletionApplied(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val resultingRevision: DocumentRevision,
) : EditorIntelligenceEvent
