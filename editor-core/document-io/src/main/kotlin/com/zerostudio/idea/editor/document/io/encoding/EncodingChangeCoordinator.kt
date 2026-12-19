package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.document.DocumentEncodingController
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.encoding.*
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException

class EncodingChangeCoordinator(
  private val documentLookup: (DocumentId) -> EditorDocument?,
  private val registry: TextEncodingRegistry,
  private val metadataStore: DocumentIoMetadataStore,
  private val encoder: TextEncoderPipeline = TextEncoderPipeline(),
  private val readBufferBytes: Int = 256 * 1024,
) : DocumentEncodingController {
  init { require(readBufferBytes > 0) }

  override suspend fun preview(
    documentId: DocumentId,
    request: EncodingChangeRequest,
  ): EncodingChangePreview {
    val document = documentLookup(documentId)
      ?: return rejectedPreview(documentId, request.expectedVersion, DocumentEncodingState(), 0L,
        EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT, "Document is unavailable")
    val initial = metadataStore.get(documentId)
    val current = initial?.encoding ?: document.metadata.textEncoding
    if (document.metadata.isReadOnly) {
      return rejectedPreview(documentId, document.version, current, document.byteLength,
        EncodingChangeRejection.DOCUMENT_READ_ONLY, "Document is read-only")
    }
    val snapshot = document.snapshot()
    try {
      if (snapshot.version != request.expectedVersion) {
        return rejectedPreview(documentId, snapshot.version, current, snapshot.byteLength,
          EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT, "Document version changed")
      }
      if (request.mode == EncodingChangeMode.REDECODE_SOURCE) {
        return rejectedPreview(documentId, snapshot.version, current, snapshot.byteLength,
          EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE,
          "Source re-decode requires a source-byte reload transaction")
      }
      val baseTarget = registry.charset(request.targetEncoding)
        ?: return rejectedPreview(documentId, snapshot.version, current, snapshot.byteLength,
          EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE, request.targetEncoding.canonicalName)
      val bom = when (request.bomPolicy) {
        EncodingBomPolicy.PRESERVE -> current.outputBom
        EncodingBomPolicy.ADD -> BomCodec.defaultFor(baseTarget)
        EncodingBomPolicy.REMOVE -> TextBom.NONE
        EncodingBomPolicy.MATCH_TARGET -> BomCodec.defaultFor(baseTarget)
      }
      val expectedBom = BomCodec.defaultFor(baseTarget)
      if (bom != TextBom.NONE && bom != expectedBom) {
        return rejectedPreview(documentId, snapshot.version, current, snapshot.byteLength,
          EncodingChangeRejection.BOM_UNSUPPORTED, "BOM does not match target charset")
      }
      val target = BomCodec.effectiveCharset(baseTarget, bom)
      val sink = object : OutputStream() {
        override fun write(value: Int) = Unit
        override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit
      }
      val encoded = try {
        withContext(Dispatchers.Default) {
          val session = encoder.session(sink, target, bom, request.unmappableCharacterPolicy == UnmappableCharacterPolicy.REPLACE)
          var offset = 0L
          var unmappableCodePoints = 0L
          while (offset < snapshot.byteLength) {
            val chunk = snapshot.read(
              com.zerostudio.idea.editor.api.model.TextRange(
                com.zerostudio.idea.editor.api.model.TextOffset(offset),
                com.zerostudio.idea.editor.api.model.TextOffset(snapshot.byteLength),
              ),
              readBufferBytes,
            )
            check(chunk.range.end.byteOffset > offset) { "Snapshot read made no forward progress" }
            if (!baseTarget.newEncoder().canEncode(chunk.text)) {
              var index = 0
              while (index < chunk.text.length) {
                val codePoint = Character.codePointAt(chunk.text, index)
                val value = String(Character.toChars(codePoint))
                if (!baseTarget.newEncoder().canEncode(value)) unmappableCodePoints++
                index += Character.charCount(codePoint)
              }
            }
            session.write(chunk.text)
            offset = chunk.range.end.byteOffset
          }
          session.finish()
          session.bytesWritten to unmappableCodePoints
        }
      } catch (failure: CharacterCodingException) {
        return rejectedPreview(documentId, snapshot.version, current, snapshot.byteLength,
          EncodingChangeRejection.UNMAPPABLE_CHARACTERS, failure.message)
      }
      val outputByteLength = encoded.first
      val unmappableCodePoints = encoded.second
      val proposed = current.copy(outputEncoding = request.targetEncoding, outputBom = bom)
      val warnings = buildSet {
        if (registry.find(request.targetEncoding)?.isStateful == true) add(EncodingChangeWarning.OUTPUT_ENCODING_IS_STATEFUL)
        if (unmappableCodePoints > 0L) add(EncodingChangeWarning.REPLACEMENT_CHARACTERS_REQUIRED)
      }
      return EncodingChangePreview(
        documentId = documentId,
        documentVersion = snapshot.version,
        currentState = current,
        proposedState = proposed,
        originalByteLength = snapshot.byteLength,
        estimatedOutputByteLength = outputByteLength,
        unmappableCodePointCount = unmappableCodePoints,
        invalidByteSequenceCount = null,
        preservesUnicodeText = unmappableCodePoints == 0L,
        canApply = true,
        warnings = warnings,
      )
    } finally {
      snapshot.close()
    }
  }

  override suspend fun apply(
    documentId: DocumentId,
    request: EncodingChangeRequest,
  ): EncodingChangeResult {
    val preview = preview(documentId, request)
    if (!preview.canApply) {
      return EncodingChangeResult.Rejected(
        preview.rejectionReason ?: EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE,
      )
    }
    val document = documentLookup(documentId)
      ?: return EncodingChangeResult.Rejected(EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT)
    if (document.version != request.expectedVersion) {
      return EncodingChangeResult.VersionConflict(request.expectedVersion, document.version)
    }
    val updated = metadataStore.update(documentId) { it.copy(encoding = preview.proposedState) }
    if (!updated) return EncodingChangeResult.Rejected(EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE)
    return EncodingChangeResult.Applied(
      newVersion = document.version,
      state = preview.proposedState,
      outputByteLength = preview.estimatedOutputByteLength,
    )
  }

  private fun rejectedPreview(
    id: DocumentId,
    version: DocumentVersion,
    state: DocumentEncodingState,
    length: Long,
    reason: EncodingChangeRejection,
    detail: String?,
  ) = EncodingChangePreview(
    documentId = id,
    documentVersion = version,
    currentState = state,
    proposedState = state,
    originalByteLength = length,
    estimatedOutputByteLength = null,
    unmappableCodePointCount = null,
    invalidByteSequenceCount = null,
    preservesUnicodeText = requestModePreservesText(reason),
    canApply = false,
    warnings = emptySet(),
    rejectionReason = reason,
  )

  private fun requestModePreservesText(reason: EncodingChangeRejection): Boolean =
    reason != EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE
}