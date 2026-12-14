package com.zerostudio.idea.flow.event.editor.language

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

public data class AnalysisRevisionToken(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val languageConfigRevision: LanguageConfigRevision,
)

/** Latest-request gate keyed by document; stale parser/LSP/highlight results cannot commit. */
public class AnalysisRevisionGate {
  private val latestByDocument =
    ConcurrentHashMap<DocumentId, AtomicReference<AnalysisRevisionToken?>>()

  public fun begin(token: AnalysisRevisionToken) {
    latestByDocument.computeIfAbsent(token.documentId) { AtomicReference(null) }.set(token)
  }

  public fun accepts(token: AnalysisRevisionToken): Boolean =
    latestByDocument[token.documentId]?.get() == token

  public fun clear(documentId: DocumentId) {
    latestByDocument.remove(documentId)
  }
}
