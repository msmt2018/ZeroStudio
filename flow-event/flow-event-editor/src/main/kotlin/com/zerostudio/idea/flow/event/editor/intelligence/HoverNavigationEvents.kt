package com.zerostudio.idea.flow.event.editor.intelligence

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision

public data class HoverRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val offsetByte: Long,
) : EditorIntelligenceEvent {
  init { require(offsetByte >= 0L) }
}

public data class HoverReceived(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val contentByteLength: Int,
) : EditorIntelligenceEvent {
  init { require(contentByteLength >= 0) }
}

public data class DefinitionRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val offsetByte: Long,
) : EditorIntelligenceEvent {
  init { require(offsetByte >= 0L) }
}

public data class DefinitionReceived(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val resultCount: Int,
) : EditorIntelligenceEvent {
  init { require(resultCount >= 0) }
}

public data class ReferencesReceived(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val resultCount: Long,
) : EditorIntelligenceEvent {
  init { require(resultCount >= 0L) }
}
