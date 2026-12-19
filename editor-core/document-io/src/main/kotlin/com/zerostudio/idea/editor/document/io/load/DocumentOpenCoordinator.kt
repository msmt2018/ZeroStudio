package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.EncodingSelectionOrigin
import com.zerostudio.idea.editor.api.model.LargeDocumentPolicy
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DocumentOpenCoordinator(
  private val router: DefaultDocumentProviderRouter,
  private val probe: EncodingProbe,
  private val selectionPolicy: EncodingSelectionPolicy,
  private val loader: StreamingDocumentLoader,
  private val defaultEncoding: TextEncodingId = TextEncodingId("UTF-8"),
) {
  private class LockEntry {
    val mutex = Mutex()
    val users = AtomicInteger(0)
  }
  private val locks = ConcurrentHashMap<String, LockEntry>()

  suspend fun open(source: DocumentSource, options: DocumentOpenOptions = DocumentOpenOptions()): DocumentOpenResult {
    val key = source.uri.normalize().toString()
    val entry = locks.compute(key) { _, existing ->
      (existing ?: LockEntry()).also { it.users.incrementAndGet() }
    }!!
    try {
      return entry.mutex.withLock {
        var handle: com.zerostudio.idea.editor.document.io.api.DocumentInputHandle? = null
        try {
          val provider = router.resolve(source)
          handle = provider.openInput(source)
          val probed = probe.probe(handle)
          val selected = selectionPolicy.select(
            probed.report,
            projectDefault = defaultEncoding,
            allowHeuristicDetection = options.detectEncoding,
          )
          val encodingId = selected.encoding ?: return@withLock DocumentOpenResult.Rejected(
            "Encoding requires user confirmation: ${selected.reason}",
          )
          val charset = java.nio.charset.Charset.forName(encodingId.canonicalName)
          val bom = probed.report.detectedBom
          val metadata = DocumentInitialMetadata(
            resource = handle.metadata,
            encoding = DocumentEncodingState(
              sourceEncoding = encodingId,
              outputEncoding = encodingId,
              sourceBom = bom,
              outputBom = bom,
              selectionOrigin = if (bom != TextBom.NONE) EncodingSelectionOrigin.BOM_DETECTION else EncodingSelectionOrigin.AUTOMATIC_DETECTION,
              detectionConfidence = probed.report.candidates.firstOrNull { it.encoding == encodingId }?.confidence,
            ),
            detectedBom = bom,
            preserveMixedLineEndings = options.preserveMixedLineEndings,
          )
          val loaded = loader.load(
            DocumentLoadPlan(source, handle, encodingId, charset, bom, options, inputStream = probed.input),
            metadata,
          )
          val pageSize = maxOf(options.initialPageBytes, 4)
          val policy = LargeDocumentPolicy(
            pageSizeBytes = pageSize,
            maxCachedPageBytes = maxOf(options.maxCachedPageBytes, pageSize.toLong()),
            maxReadWindowBytes = maxOf(pageSize, 1024 * 1024),
          )
          val storage = (loaded.document as PieceTreeEditorDocument)
          DocumentOpenResult.Opened(storage)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (failure: DocumentIoFailure) {
          DocumentOpenResult.Rejected(failure.message ?: "Document I/O rejected")
        } catch (failure: Throwable) {
          DocumentOpenResult.Failed(failure)
        } finally {
          handle?.close()
        }
      }
    } finally {
      if (entry.users.decrementAndGet() == 0) locks.remove(key, entry)
    }
  }
}