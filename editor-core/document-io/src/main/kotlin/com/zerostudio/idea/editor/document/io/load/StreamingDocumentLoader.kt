package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import com.zerostudio.idea.editor.document.io.encoding.TextDecoderPipeline
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.CancellationException
import java.util.UUID

class StreamingDocumentLoader(
  private val decoder: TextDecoderPipeline = TextDecoderPipeline(),
  private val saveHandlerFactory: (DocumentInitialMetadata) -> DocumentSaveHandler,
) {
  suspend fun load(
    plan: DocumentLoadPlan,
    initialMetadata: DocumentInitialMetadata,
    onProgress: ((DocumentLoadProgress) -> Unit)? = null,
  ): DocumentLoadResult {
    val builder = PieceTreeDocumentBuilder(plan.charset)
    var bytesRead = 0L
    var decodedCharacters = 0L
    try {
      val stats = decoder.decode(
        input = plan.input.stream,
        charset = plan.charset,
        invalidPolicy = com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy.REJECT,
        unmappablePolicy = com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy.REJECT,
      ) { chunk ->
        builder.appendDecodedChunk(chunk)
        decodedCharacters += chunk.length
        onProgress?.invoke(
          DocumentLoadProgress(DocumentIoStage.DECODING, bytesRead, plan.input.metadata.byteLength, decodedCharacters),
        )
      }
      bytesRead = stats.bytesRead
      val storage = builder.build()
      val metadata = initialMetadata.toDocumentMetadata(plan.options.readOnly)
      val document = PieceTreeEditorDocument(
        id = DocumentId(UUID.randomUUID().toString()),
        storage = storage,
        metadata = metadata,
        saveHandler = saveHandlerFactory(initialMetadata),
      )
      onProgress?.invoke(
        DocumentLoadProgress(DocumentIoStage.COMPLETED, bytesRead, plan.input.metadata.byteLength, decodedCharacters),
      )
      return DocumentLoadResult(document, initialMetadata, bytesRead, decodedCharacters)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } finally {
      plan.input.close()
    }
  }
}