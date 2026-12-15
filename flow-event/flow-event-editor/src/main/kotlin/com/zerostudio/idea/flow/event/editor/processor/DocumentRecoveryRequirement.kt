package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration

/** Minimum snapshot position required to safely resume one paused consumer. */
public data class DocumentRecoveryRequirement(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val lastAppliedRevision: DocumentRevision,
  public val lastAppliedSequence: DocumentSequence,
  public val minimumRequiredRevision: DocumentRevision,
  public val minimumRequiredSequence: DocumentSequence,
)
