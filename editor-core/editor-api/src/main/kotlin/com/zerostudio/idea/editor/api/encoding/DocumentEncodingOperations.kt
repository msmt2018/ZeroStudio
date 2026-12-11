package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId

enum class EncodingChangeMode {
  /** Re-decode the original source bytes. This can change the visible Unicode text. */
  REDECODE_SOURCE,
  /** Preserve the current Unicode text and change the charset used for future serialization. */
  CHANGE_OUTPUT_ENCODING,
}

enum class InvalidByteSequencePolicy { REJECT, REPLACE }
enum class UnmappableCharacterPolicy { REJECT, REPLACE }
enum class EncodingBomPolicy { PRESERVE, ADD, REMOVE, MATCH_TARGET }

enum class EncodingChangeWarning {
  REDECODING_CHANGES_DOCUMENT_TEXT,
  UNSAVED_EDITS_WOULD_BE_REPLACED,
  REPLACEMENT_CHARACTERS_REQUIRED,
  OUTPUT_ENCODING_IS_STATEFUL,
  BOM_NOT_SUPPORTED_BY_TARGET,
  ESTIMATED_OUTPUT_SIZE,
}

data class EncodingChangeRequest(
  val expectedVersion: DocumentVersion,
  val targetEncoding: TextEncodingId,
  val mode: EncodingChangeMode,
  val invalidByteSequencePolicy: InvalidByteSequencePolicy = InvalidByteSequencePolicy.REJECT,
  val unmappableCharacterPolicy: UnmappableCharacterPolicy = UnmappableCharacterPolicy.REJECT,
  val bomPolicy: EncodingBomPolicy = EncodingBomPolicy.PRESERVE,
  val allowDiscardingUnsavedEdits: Boolean = false,
) {
  init { require(targetEncoding.canonicalName.isNotBlank()) }
}

data class EncodingChangePreview(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val currentState: DocumentEncodingState,
  val proposedState: DocumentEncodingState,
  val originalByteLength: Long,
  val estimatedOutputByteLength: Long?,
  val unmappableCodePointCount: Long?,
  val invalidByteSequenceCount: Long?,
  val preservesUnicodeText: Boolean,
  val canApply: Boolean,
  val warnings: Set<EncodingChangeWarning> = emptySet(),
  val rejectionReason: EncodingChangeRejection? = null,
) {
  init {
    require(originalByteLength >= 0L)
    require(estimatedOutputByteLength == null || estimatedOutputByteLength >= 0L)
    require(unmappableCodePointCount == null || unmappableCodePointCount >= 0L)
    require(invalidByteSequenceCount == null || invalidByteSequenceCount >= 0L)
    require(canApply == (rejectionReason == null))
  }
}

enum class EncodingChangeRejection {
  TARGET_ENCODING_UNAVAILABLE,
  SOURCE_BYTES_UNAVAILABLE,
  INVALID_SOURCE_BYTE_SEQUENCE,
  UNMAPPABLE_CHARACTERS,
  UNSAVED_EDITS_WOULD_BE_LOST,
  DOCUMENT_VERSION_CONFLICT,
  BOM_UNSUPPORTED,
  DOCUMENT_READ_ONLY,
}

sealed interface EncodingChangeResult {
  data class Applied(
    val newVersion: DocumentVersion,
    val state: DocumentEncodingState,
    val outputByteLength: Long?,
  ) : EncodingChangeResult

  data class VersionConflict(
    val expectedVersion: DocumentVersion,
    val currentVersion: DocumentVersion,
  ) : EncodingChangeResult

  data class Rejected(
    val reason: EncodingChangeRejection,
    val detail: String? = null,
  ) : EncodingChangeResult

  data class Failed(val cause: Throwable) : EncodingChangeResult
}

/**
 * Coordinates encoding preview and changes with the document storage implementation.
 * Implementations must use streaming codecs and must not materialize the complete source file.
 */
interface DocumentEncodingController {
  suspend fun preview(
    documentId: DocumentId,
    request: EncodingChangeRequest,
  ): EncodingChangePreview

  suspend fun apply(
    documentId: DocumentId,
    request: EncodingChangeRequest,
  ): EncodingChangeResult
}

/** Raw-byte detection is kept separate from decoded-document operations. */
interface DocumentEncodingDetectionController {
  suspend fun detect(
    input: EncodingDetectionInput,
    options: EncodingDetectionOptions = EncodingDetectionOptions(),
  ): EncodingDetectionReport
}
