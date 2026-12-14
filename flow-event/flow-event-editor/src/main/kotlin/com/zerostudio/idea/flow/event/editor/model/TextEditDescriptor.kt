package com.zerostudio.idea.flow.event.editor.model

/**
 * One edit expressed against the transaction's base revision.
 *
 * Exactly one representation is used for non-empty inserted content: bounded inline UTF-8 text
 * or an immutable payload reference. Deletions have no inserted payload.
 */
public data class TextEditDescriptor(
  public val range: TextByteRange,
  public val insertedByteLength: Long,
  public val inlineReplacement: String? = null,
  public val payloadReference: ChangePayloadReference? = null,
) {
  init {
    require(insertedByteLength >= 0L) { "Inserted byte length must be non-negative" }
    require(!(inlineReplacement != null && payloadReference != null)) {
      "Inline replacement and payload reference are mutually exclusive"
    }

    if (inlineReplacement != null) {
      val actualLength = Utf8ByteLength.count(inlineReplacement)
      require(actualLength <= EditorPayloadLimits.MAX_INLINE_REPLACEMENT_BYTES) {
        "Inline replacement exceeds the maximum UTF-8 payload budget; use a payload reference"
      }
      require(actualLength == insertedByteLength) {
        "Inline replacement UTF-8 byte length does not match insertedByteLength"
      }
    } else if (payloadReference != null) {
      require(payloadReference.byteLength == insertedByteLength) {
        "Payload reference byte length does not match insertedByteLength"
      }
    } else {
      require(insertedByteLength == 0L) {
        "Inserted content requires inline text or a payload reference"
      }
    }
  }

  public val deletedByteLength: Long
    get() = range.length
}
