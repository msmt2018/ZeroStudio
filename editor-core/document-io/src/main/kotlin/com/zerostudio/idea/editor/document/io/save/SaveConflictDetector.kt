package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata

class SaveConflictDetector {
  fun hasConflict(checkpoint: SaveVersionCheckpoint, current: DocumentResourceMetadata): Boolean {
    if (checkpoint.sourceUri != current.uri.toString()) return true
    val expected = checkpoint.providerRevision ?: return false
    val observed = current.providerRevision ?: return false
    return expected != observed
  }
}