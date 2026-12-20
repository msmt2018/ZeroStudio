package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import com.zerostudio.idea.editor.api.document.LargeDocumentPolicy
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import com.zerostudio.idea.editor.document.io.encoding.BomCodec
import com.zerostudio.idea.editor.document.io.encoding.TextDecoderPipeline
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.metadata.LineEndingTracker
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.CancellationException
import java.util.UUID

class StreamingDocumentLoader(
  private val decoder: TextDecoderPipeline = TextDecoderPipeline(),
  private val saveHandlerFactory: (DocumentInitialMetadata) -> DocumentSaveHandler,
  private val metadataStore: DocumentIoMetadataStore? = null,
) {
  fun removeMetadata(documentId: DocumentId) {
    metadataStore?.remove(documentId)
  }

  suspend fun load(
    plan: DocumentLoadPlan,
    initialMetadata: DocumentInitialMetadata,
    onProgress: ((DocumentLoadProgress) -> Unit)? = null,
  ): DocumentLoadResult {
    val builder = PieceTreeDocumentBuilder(plan.charset)
    val lineEndings = LineEndingTracker()
    var decodedCharacters = 0L
    try {
      val stats = decoder.decode(
        input = BomCodec.strip(plan.inputStream, plan.bom),
        charset = plan.charset,
        invalidPolicy = if (plan.strictDecoding) InvalidByteSequencePolicy.REJECT else InvalidByteSequencePolicy.REPLACE,
        unmappablePolicy = if (plan.strictDecoding) UnmappableCharacterPolicy.REJECT else UnmappableCharacterPolicy.REPLACE,
        onProgress = { bytesRead, characters ->
          onProgress?.invoke(
            DocumentLoadProgress(
              DocumentIoStage.DECODING,
              bytesRead + BomCodec.byteLength(plan.bom),
              plan.input.metadata.byteLength,
              characters,
            ),
          )
        },
      ) { chunk ->
        lineEndings.accept(chunk)
        builder.appendDecodedChunk(chunk)
        decodedCharacters = Math.addExact(decodedCharacters, chunk.length.toLong())
      }
      val eol = lineEndings.finish()
      val loadedMetadata = initialMetadata.withLineEndingStatistics(
        mapOf("LF" to eol.lf, "CRLF" to eol.crlf, "CR" to eol.cr),
        eol.map,
        eol.hasFinalNewline,
      )
      val storage = builder.build()
      val pageSize = maxOf(plan.options.initialPageBytes, 4)
      val policy = LargeDocumentPolicy(
        pageSizeBytes = pageSize.toLong(),
        maxCachedPageBytes = maxOf(plan.options.maxCachedPageBytes, pageSize.toLong()),
        maxReadWindowBytes = maxOf(pageSize.toLong(), 1024L * 1024L),
      )
      val document = try {
        PieceTreeEditorDocument(
          id = DocumentId(UUID.randomUUID().toString()),
          storage = storage,
          metadata = loadedMetadata.toDocumentMetadata(plan.options.readOnly),
          saveHandler = saveHandlerFactory(loadedMetadata),
          policy = policy,
        )
      } catch (failure: Throwable) {
        storage.close()
        throw failure
      }
      try {
        metadataStore?.put(document.id, loadedMetadata)
        val bytes = Math.addExact(stats.bytesRead, BomCodec.byteLength(plan.bom).toLong())
        onProgress?.invoke(DocumentLoadProgress(DocumentIoStage.COMPLETED, bytes, plan.input.metadata.byteLength, decodedCharacters))
        return DocumentLoadResult(document, loadedMetadata, bytes, decodedCharacters)
      } catch (failure: Throwable) {
        metadataStore?.remove(document.id)
        document.close()
        throw failure
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } finally {
      runCatching { plan.input.close() }
      runCatching { plan.inputHandle.close() }
    }
  }
}