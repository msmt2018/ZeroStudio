package com.zerostudio.idea.flow.event.editor.language

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public data class DiagnosticsPublished(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val diagnosticCount: Int,
  public val affectedRanges: List<TextByteRange>,
) : EditorLanguageEvent {
  init {
    require(diagnosticCount >= 0)
    require(affectedRanges.size <= MAX_DIAGNOSTIC_RANGES)
  }

  private companion object {
    const val MAX_DIAGNOSTIC_RANGES = 4_096
  }
}

public data class DiagnosticsCleared(
  public val documentId: DocumentId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
) : EditorLanguageEvent
