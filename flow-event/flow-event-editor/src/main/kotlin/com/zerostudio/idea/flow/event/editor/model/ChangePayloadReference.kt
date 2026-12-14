package com.zerostudio.idea.flow.event.editor.model

import com.zerostudio.idea.flow.event.contracts.common.ResourceId

/**
 * Reference to immutable replacement bytes held by a separately managed payload owner.
 *
 * This value does not itself own or release the resource. The producer/consumer lease protocol
 * added by the stream layer is responsible for lifetime and bounded reads.
 */
public data class ChangePayloadReference(
  public val resourceId: ResourceId,
  public val byteLength: Long,
  public val contentType: ContentType = ContentType.UTF8_TEXT,
) {
  init {
    require(byteLength > 0L) { "Payload references must describe a non-empty payload" }
  }
}

public enum class ContentType {
  UTF8_TEXT,
  BINARY,
  EDIT_BATCH,
}
