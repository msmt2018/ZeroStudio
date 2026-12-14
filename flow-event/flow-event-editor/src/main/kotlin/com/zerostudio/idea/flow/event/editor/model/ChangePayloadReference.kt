package com.zerostudio.idea.flow.event.editor.model

import com.zerostudio.idea.flow.event.contracts.common.ResourceId

/**
 * Reference to immutable replacement bytes held by a separately managed payload owner.
 *
 * The digest is SHA-256 over the complete payload bytes. This value does not own or release the
 * resource; ChangePayloadStore leases govern bounded reads and resource lifetime.
 */
public data class ChangePayloadReference(
  public val resourceId: ResourceId,
  public val byteLength: Long,
  public val contentDigest: String,
  public val contentType: ContentType = ContentType.UTF8_TEXT,
) {
  init {
    require(byteLength > 0L) { "Payload references must describe a non-empty payload" }
    require(contentDigest.length == 64 && contentDigest.all { it in '0'..'9' || it in 'a'..'f' }) {
      "Payload contentDigest must be a lowercase SHA-256 hex digest"
    }
  }
}

public enum class ContentType {
  UTF8_TEXT,
  BINARY,
  EDIT_BATCH,
}
