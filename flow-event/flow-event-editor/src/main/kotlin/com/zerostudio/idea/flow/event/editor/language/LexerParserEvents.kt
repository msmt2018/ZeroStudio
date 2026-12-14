package com.zerostudio.idea.flow.event.editor.language

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public enum class AnalysisKind { LEXER, PARSER, INCREMENTAL_PARSE, FOLDING, SYMBOL_INDEX }

public data class AnalysisStarted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val kind: AnalysisKind,
  public val affectedRange: TextByteRange?,
) : EditorLanguageEvent

public data class AnalysisCompleted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val kind: AnalysisKind,
  public val processedByteCount: Long,
  public val producedItemCount: Long,
) : EditorLanguageEvent {
  init {
    require(processedByteCount >= 0L && producedItemCount >= 0L)
  }
}

public enum class AnalysisFailureCode {
  CANCELLED,
  INPUT_UNAVAILABLE,
  RESOURCE_EXHAUSTED,
  PARSE_FAILURE,
  INTERNAL,
}

public data class AnalysisFailed(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
  public val kind: AnalysisKind,
  public val failureCode: AnalysisFailureCode,
) : EditorLanguageEvent
