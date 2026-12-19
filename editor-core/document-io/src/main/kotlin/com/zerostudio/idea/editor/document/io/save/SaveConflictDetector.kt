package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata

class SaveConflictDetector {
  fun hasConflict(checkpoint: SaveVersionCheckpoint, current: DocumentResourceMetadata): Boolean {
    if (checkpoint.sourceUri != current.uri.toString()) return true
    val expectedRevision = checkpoint.providerRevision
    val observedRevision = current.providerRevision
    if (expectedRevision != null && observedRevision != null) return expectedRevision != observedRevision
    val sizeConflict = checkpoint.byteLength != null && current.byteLength != null &&
      checkpoint.byteLength != current.byteLength
    val timeConflict = checkpoint.modifiedAtMillis != null && current.modifiedAtMillis != null &&
      checkpoint.modifiedAtMillis != current.modifiedAtMillis
    return sizeConflict || timeConflict
  }
}