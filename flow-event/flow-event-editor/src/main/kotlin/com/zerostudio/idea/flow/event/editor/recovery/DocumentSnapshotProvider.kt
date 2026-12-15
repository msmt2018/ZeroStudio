package com.zerostudio.idea.flow.event.editor.recovery

/** Acquires a stable snapshot lease satisfying a specific consumer recovery request. */
public fun interface DocumentSnapshotProvider {
  public suspend fun acquire(request: DocumentResyncRequest): DocumentSnapshotLease?
}
