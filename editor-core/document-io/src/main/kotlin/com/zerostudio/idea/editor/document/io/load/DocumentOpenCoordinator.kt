package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.EncodingSelectionOrigin
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.document.io.provider.ProviderIdentityNormalizer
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
  private val consistencyGuard: DocumentOpenConsistencyGuard = DocumentOpenConsistencyGuard(),
) {
  private class LockEntry {
    val mutex = Mutex()
    val users = AtomicInteger(0)
  }
  private val locks = ConcurrentHashMap<String, LockEntry>()

  suspend fun open(
    source: DocumentSource,
    options: DocumentOpenOptions = DocumentOpenOptions(),
    onProgress: ((DocumentLoadProgress) -> Unit)? = null,
  ): DocumentOpenResult {
    val key = ProviderIdentityNormalizer.normalize(source)
    val entry = locks.compute(key) { _, existing ->
      (existing ?: LockEntry()).also { it.users.incrementAndGet() }
    }!!
    try {
      return entry.mutex.withLock {
        var handle: com.zerostudio.idea.editor.document.io.api.DocumentInputHandle? = null
        try {
          val provider = router.resolve(source)
          val inputHandle = provider.openInput(source)
          handle = inputHandle
          val probed = probe.probe(inputHandle)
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
            resource = inputHandle.metadata,
            encoding = DocumentEncodingState(
              sourceEncoding = encodingId,
              outputEncoding = encodingId,
              sourceBom = bom,
              outputBom = bom,
              selectionOrigin = when (selected.reason) {
                "byte-order-mark" -> EncodingSelectionOrigin.BOM_DETECTION
                "detector-recommendation" -> EncodingSelectionOrigin.AUTOMATIC_DETECTION
                "explicit" -> EncodingSelectionOrigin.EXPLICIT_OPEN_ARGUMENT
                "project-default" -> EncodingSelectionOrigin.PROJECT_DEFAULT
                else -> EncodingSelectionOrigin.APPLICATION_DEFAULT
              },
              detectionConfidence = probed.report.candidates.firstOrNull { it.encoding == encodingId }?.confidence,
            ),
            detectedBom = bom,
            preserveMixedLineEndings = options.preserveMixedLineEndings,
          )
          val loaded = loader.load(
            DocumentLoadPlan(source, inputHandle, encodingId, charset, bom, options, inputStream = probed.input),
            metadata,
            onProgress,
          )
          handle = null
          try {
            consistencyGuard.verify(provider, source, inputHandle.metadata)
            DocumentOpenResult.Opened(loaded.document)
          } catch (failure: Throwable) {
            loaded.document.close()
            loader.removeMetadata(loaded.document.id)
            throw failure
          }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (failure: DocumentIoFailure) {
          DocumentOpenResult.Rejected(failure.message ?: "Document I/O rejected")
        } catch (failure: Exception) {
          DocumentOpenResult.Failed(failure)
        } finally {
          runCatching { handle?.close() }
        }
      }
    } finally {
      if (entry.users.decrementAndGet() == 0) locks.remove(key, entry)
    }
  }
}