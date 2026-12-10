package com.zerostudio.idea.editor.api.model

/**
 * Stable charset identifier. The value is the canonical name returned by the registered charset
 * provider (normally an IANA-compatible name such as UTF-8, windows-1252 or Shift_JIS).
 *
 * Do not use an enum: charset registries evolve and third-party providers may add vendor or
 * application-specific encodings at runtime.
 */
@JvmInline
value class TextEncodingId(val canonicalName: String) {
  init {
    require(canonicalName.isNotBlank())
    require(canonicalName == canonicalName.trim())
  }

  override fun toString(): String = canonicalName
}

enum class TextByteOrder { NOT_APPLICABLE, BIG_ENDIAN, LITTLE_ENDIAN, UNKNOWN }

enum class TextBom {
  NONE,
  UTF_8,
  UTF_16_BE,
  UTF_16_LE,
  UTF_32_BE,
  UTF_32_LE,
  OTHER,
}

enum class EncodingSelectionOrigin {
  BOM_DETECTION,
  AUTOMATIC_DETECTION,
  USER_SELECTION,
  EXPLICIT_OPEN_ARGUMENT,
  PROJECT_DEFAULT,
  APPLICATION_DEFAULT,
}

data class DocumentEncodingState(
  /** Charset used to decode the source bytes into the document's Unicode text. */
  val sourceEncoding: TextEncodingId = TextEncodingId("UTF-8"),
  /** Charset used when serializing the current Unicode document. */
  val outputEncoding: TextEncodingId = sourceEncoding,
  val sourceBom: TextBom = TextBom.NONE,
  val outputBom: TextBom = sourceBom,
  val selectionOrigin: EncodingSelectionOrigin = EncodingSelectionOrigin.APPLICATION_DEFAULT,
  /** Confidence from the detection report, null when no automatic detection was performed. */
  val detectionConfidence: Double? = null,
) {
  init {
    require(detectionConfidence == null || detectionConfidence.isFinite() &&
      detectionConfidence in 0.0..1.0)
  }

  val requiresTranscoding: Boolean get() =
    !sourceEncoding.canonicalName.equals(outputEncoding.canonicalName, ignoreCase = true) ||
      sourceBom != outputBom
}
