package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState

/**
 * Atomically replaces a consumer projection from a bounded snapshot lease.
 *
 * Implementations must close no owner resources, must not retain the lease beyond the call, and
 * return the exact cursor represented by the installed snapshot.
 */
public fun interface DocumentSnapshotInstaller {
  public suspend fun install(snapshot: DocumentSnapshotLease): ConsumerRevisionState
}
