package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor

/** Validates snapshot identity and whether it covers the requested recovery position. */
public object SnapshotRevisionValidator {
  public fun validate(
    request: DocumentResyncRequest,
    snapshot: DocumentSnapshotDescriptor,
  ): ResyncResult.ResyncRejectionReason? {
    if (snapshot.documentId != request.documentId) {
      return ResyncResult.ResyncRejectionReason.WRONG_DOCUMENT
    }
    if (snapshot.streamGeneration < request.streamGeneration) {
      return ResyncResult.ResyncRejectionReason.STALE_GENERATION
    }
    if (snapshot.streamGeneration == request.streamGeneration) {
      if (snapshot.revision < request.minimumRequiredRevision) {
        return ResyncResult.ResyncRejectionReason.STALE_REVISION
      }
      if (snapshot.sequence < request.minimumRequiredSequence) {
        return ResyncResult.ResyncRejectionReason.STALE_SEQUENCE
      }
    }
    return null
  }
}
