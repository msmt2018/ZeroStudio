package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.LargeDocumentPolicy
import com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import com.zerostudio.idea.editor.document.io.encoding.BomCodec
import com.zerostudio.idea.editor.document.io.encoding.TextDecoderPipeline
import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.metadata.LineEndingTracker
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.CancellationException
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

class StreamingDocumentLoader(
  private val decoder: TextDecoderPipeline? = null,
  private val saveHandlerFactory: (DocumentInitialMetadata) -> DocumentSaveHandler,
  private val metadataStore: DocumentIoMetadataStore? = null,
  private val runtime: DocumentIoRuntime = DocumentIoRuntime(),
) {
  private val decoderPipeline = decoder ?: TextDecoderPipeline(dispatcher = runtime.dispatchers.codec)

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
    val digest = MessageDigest.getInstance("SHA-256")
    val fingerprintInput = DigestCountingInputStream(plan.inputStream, digest)
    var decodedCharacters = 0L
    try {
      val stats = runtime.execute(
        stage = DocumentIoStage.DECODING,
        dispatcher = runtime.dispatchers.codec,
        bytes = { it.bytesRead },
      ) {
        decoderPipeline.decode(
          input = BomCodec.strip(fingerprintInput, plan.bom),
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
      }
      val eol = lineEndings.finish()
      val loadedMetadata = initialMetadata.withLineEndingStatistics(
        mapOf("LF" to eol.lf, "CRLF" to eol.crlf, "CR" to eol.cr),
        eol.map,
        eol.hasFinalNewline,
      ).copy(
        sourceFingerprintSha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) },
        sourceFingerprintBytes = fingerprintInput.bytesRead,
      )
      val storage = builder.build()
      val pageSize = maxOf(plan.options.initialPageBytes, 4)
      val policy = LargeDocumentPolicy(
        pageSizeBytes = pageSize,
        maxCachedPageBytes = maxOf(plan.options.maxCachedPageBytes, pageSize.toLong()),
        maxReadWindowBytes = maxOf(pageSize, 1024 * 1024),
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
        onProgress?.invoke(
          DocumentLoadProgress(DocumentIoStage.COMPLETED, bytes, plan.input.metadata.byteLength, decodedCharacters),
        )
        return DocumentLoadResult(document, loadedMetadata, bytes, decodedCharacters)
      } catch (failure: Throwable) {
        metadataStore?.remove(document.id)
        document.close()
        throw failure
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } finally {
      plan.input.close()
    }
  }

  private class DigestCountingInputStream(
    input: InputStream,
    private val digest: MessageDigest,
  ) : FilterInputStream(input) {
    var bytesRead: Long = 0L
      private set

    override fun read(): Int {
      val value = super.read()
      if (value >= 0) {
        digest.update(value.toByte())
        bytesRead = Math.addExact(bytesRead, 1L)
      }
      return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
      val count = super.read(buffer, offset, length)
      if (count > 0) {
        digest.update(buffer, offset, count)
        bytesRead = Math.addExact(bytesRead, count.toLong())
      }
      return count
    }

    override fun skip(count: Long): Long {
      if (count <= 0L) return 0L
      val buffer = ByteArray(minOf(8192L, count).toInt())
      var skipped = 0L
      while (skipped < count) {
        val read = read(buffer, 0, minOf(buffer.size.toLong(), count - skipped).toInt())
        if (read < 0) break
        if (read == 0) continue
        skipped += read.toLong()
      }
      return skipped
    }
  }
}
