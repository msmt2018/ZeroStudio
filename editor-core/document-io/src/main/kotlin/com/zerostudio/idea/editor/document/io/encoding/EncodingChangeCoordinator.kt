package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.encoding.DocumentEncodingController
import com.zerostudio.idea.editor.api.encoding.EncodingBomPolicy
import com.zerostudio.idea.editor.api.encoding.EncodingChangeMode
import com.zerostudio.idea.editor.api.encoding.EncodingChangePreview
import com.zerostudio.idea.editor.api.encoding.EncodingChangeRejection
import com.zerostudio.idea.editor.api.encoding.EncodingChangeRequest
import com.zerostudio.idea.editor.api.encoding.EncodingChangeResult
import com.zerostudio.idea.editor.api.encoding.EncodingChangeWarning
import com.zerostudio.idea.editor.api.encoding.TextEncodingRegistry
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CharsetEncoder
import kotlin.coroutines.coroutineContext

/**
 * Coordinates previewing and applying output-encoding changes against one immutable document
 * snapshot without materializing the full document in memory.
 *
 * Output-encoding changes preserve the in-memory Unicode text and only update the serialization
 * metadata stored in [metadataStore]. Destructive source re-decoding is intentionally handled by
 * [SourceReDecodeCoordinator] through a host-supplied atomic reload transaction.
 */
class EncodingChangeCoordinator(
  private val documentLookup: (DocumentId) -> EditorDocument?,
  private val registry: TextEncodingRegistry,
  private val metadataStore: DocumentIoMetadataStore,
  private val encoder: TextEncoderPipeline = TextEncoderPipeline(),
  private val readBufferBytes: Int = DEFAULT_READ_BUFFER_BYTES,
  private val codecDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DocumentEncodingController {

  init {
    require(readBufferBytes > 0) { "readBufferBytes must be positive" }
  }

  override suspend fun preview(
    documentId: DocumentId,
    request: EncodingChangeRequest,
  ): EncodingChangePreview {
    val document = documentLookup(documentId)
      ?: return rejectedPreview(
        id = documentId,
        version = request.expectedVersion,
        state = DocumentEncodingState(),
        length = 0L,
        reason = EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT,
      )
    val initial = metadataStore.get(documentId)
    val current = initial?.encoding ?: document.metadata.textEncoding
    if (document.metadata.isReadOnly) {
      return rejectedPreview(
        id = documentId,
        version = document.version,
        state = current,
        length = document.byteLength,
        reason = EncodingChangeRejection.DOCUMENT_READ_ONLY,
      )
    }

    val snapshot = document.snapshot()
    try {
      if (snapshot.version != request.expectedVersion) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT,
        )
      }
      if (request.mode == EncodingChangeMode.REDECODE_SOURCE) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE,
        )
      }

      val baseTarget = registry.charset(request.targetEncoding)
        ?: return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE,
        )

      val expectedBom = BomCodec.defaultFor(baseTarget)
      val bom = when (request.bomPolicy) {
        EncodingBomPolicy.PRESERVE -> current.outputBom
        EncodingBomPolicy.ADD -> expectedBom
        EncodingBomPolicy.REMOVE -> TextBom.NONE
        EncodingBomPolicy.MATCH_TARGET -> expectedBom
      }
      if (bom != TextBom.NONE && bom != expectedBom) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.BOM_UNSUPPORTED,
        )
      }

      val target = BomCodec.effectiveCharset(baseTarget, bom)
      val probeEncoder = try {
        target.newEncoder()
      } catch (_: UnsupportedOperationException) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE,
        )
      }

      val replaceUnmappable =
        request.unmappableCharacterPolicy == UnmappableCharacterPolicy.REPLACE
      val (outputByteLength, unmappableCodePoints) = try {
        withContext(codecDispatcher) {
          val sink = CountingNullOutputStream
          val session = encoder.session(
            output = sink,
            charset = target,
            bom = bom,
            replaceUnmappable = replaceUnmappable,
          )
          var offset = 0L
          var unmappableCount = 0L
          val documentEnd = snapshot.byteLength
          while (offset < documentEnd) {
            coroutineContext.ensureActive()
            val chunk = snapshot.read(
              TextRange(TextOffset(offset), TextOffset(documentEnd)),
              readBufferBytes,
            )
            check(chunk.range.end.byteOffset > offset) {
              "Snapshot read made no forward progress"
            }
            unmappableCount += countUnmappableCodePoints(probeEncoder, chunk.text)
            session.write(chunk.text)
            offset = chunk.range.end.byteOffset
          }
          coroutineContext.ensureActive()
          session.finish()
          session.bytesWritten to unmappableCount
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: CharacterCodingException) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.UNMAPPABLE_CHARACTERS,
        )
      } catch (_: UnsupportedOperationException) {
        return rejectedPreview(
          id = documentId,
          version = snapshot.version,
          state = current,
          length = snapshot.byteLength,
          reason = EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE,
        )
      }

      val proposed = current.copy(
        outputEncoding = request.targetEncoding,
        outputBom = bom,
      )
      val warnings = buildSet {
        if (registry.find(request.targetEncoding)?.isStateful == true) {
          add(EncodingChangeWarning.OUTPUT_ENCODING_IS_STATEFUL)
        }
        if (unmappableCodePoints > 0L) {
          add(EncodingChangeWarning.REPLACEMENT_CHARACTERS_REQUIRED)
        }
        if (request.bomPolicy == EncodingBomPolicy.ADD && expectedBom == TextBom.NONE) {
          add(EncodingChangeWarning.BOM_NOT_SUPPORTED_BY_TARGET)
        }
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
    val document = documentLookup(documentId)
      ?: return EncodingChangeResult.Rejected(EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT)

    if (!preview.canApply) {
      val reason = preview.rejectionReason ?: EncodingChangeRejection.TARGET_ENCODING_UNAVAILABLE
      return if (reason == EncodingChangeRejection.DOCUMENT_VERSION_CONFLICT &&
        preview.documentVersion != request.expectedVersion
      ) {
        EncodingChangeResult.VersionConflict(request.expectedVersion, preview.documentVersion)
      } else {
        EncodingChangeResult.Rejected(reason)
      }
    }

    if (document.metadata.isReadOnly) {
      return EncodingChangeResult.Rejected(EncodingChangeRejection.DOCUMENT_READ_ONLY)
    }
    if (document.version != request.expectedVersion) {
      return EncodingChangeResult.VersionConflict(request.expectedVersion, document.version)
    }

    val updated = metadataStore.update(documentId) { current ->
      current.copy(encoding = preview.proposedState)
    }
    if (!updated) {
      return EncodingChangeResult.Rejected(EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE)
    }

    return EncodingChangeResult.Applied(
      newVersion = document.version,
      state = preview.proposedState,
      outputByteLength = preview.estimatedOutputByteLength,
    )
  }

  /**
   * Reuses a single [CharsetEncoder] to count unmappable Unicode scalar values without allocating
   * an encoder per chunk or a String per supplementary code point.
   */
  private fun countUnmappableCodePoints(
    probeEncoder: CharsetEncoder,
    text: String,
  ): Long {
    if (text.isEmpty() || probeEncoder.canEncode(text)) return 0L
    var count = 0L
    var index = 0
    while (index < text.length) {
      val codePoint = Character.codePointAt(text, index)
      val charCount = Character.charCount(codePoint)
      val encodable = if (charCount == 1) {
        probeEncoder.canEncode(text[index])
      } else {
        probeEncoder.canEncode(CharBuffer.wrap(text, index, index + charCount))
      }
      if (!encodable) count++
      index += charCount
    }
    return count
  }

  private fun rejectedPreview(
    id: DocumentId,
    version: DocumentVersion,
    state: DocumentEncodingState,
    length: Long,
    reason: EncodingChangeRejection,
  ) = EncodingChangePreview(
    documentId = id,
    documentVersion = version,
    currentState = state,
    proposedState = state,
    originalByteLength = length,
    estimatedOutputByteLength = null,
    unmappableCodePointCount = null,
    invalidByteSequenceCount = null,
    preservesUnicodeText = reason != EncodingChangeRejection.SOURCE_BYTES_UNAVAILABLE,
    canApply = false,
    warnings = emptySet(),
    rejectionReason = reason,
  )

  private object CountingNullOutputStream : OutputStream() {
    override fun write(value: Int) = Unit
    override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit
  }

  companion object {
    const val DEFAULT_READ_BUFFER_BYTES: Int = 256 * 1024
  }
}