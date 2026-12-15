package com.zerostudio.idea.flow.event.editor.model

/** Resource owner for large immutable transaction payloads; never materializes a full document. */
public interface ChangePayloadStore {
  /** Returns a bounded-read lease, or null when the referenced immutable payload is unavailable. */
  public suspend fun acquire(reference: ChangePayloadReference): ChangePayloadLease?
}

/**
 * A lease pins one immutable payload while a consumer reads it.
 *
 * Implementations must bound each read by maxBytes and verify the complete SHA-256 contentDigest
 * before reporting integrity success. Callers must close every acquired lease.
 */
public interface ChangePayloadLease : AutoCloseable {
  public val reference: ChangePayloadReference

  /**
   * Reads at most maxBytes from offset; offset is a UTF-8 byte offset for text payloads and a raw
   * byte offset for binary/edit-batch payloads. Empty output denotes EOF.
   */
  public suspend fun readRange(offset: Long, maxBytes: Int): ByteArray

  public suspend fun verifyIntegrity(): Boolean

  override fun close()
}
