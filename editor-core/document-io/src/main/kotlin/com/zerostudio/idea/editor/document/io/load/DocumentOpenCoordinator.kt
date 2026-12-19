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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class DocumentOpenCoordinator(
  private val router: DefaultDocumentProviderRouter,
  private val probe: EncodingProbe,
  private val selectionPolicy: EncodingSelectionPolicy,
  private val loader: StreamingDocumentLoader,
  private val defaultEncoding: TextEncodingId = TextEncodingId("UTF-8"),
) {
  private val locks = ConcurrentHashMap<String, ReentrantLock>()

  suspend fun open(source: DocumentSource, options: DocumentOpenOptions = DocumentOpenOptions()): DocumentOpenResult {
    val lock = locks.computeIfAbsent(source.uri.toString()) { ReentrantLock() }
    return lock.withLock {
      var handle: com.zerostudio.idea.editor.document.io.api.DocumentInputHandle? = null
      try {
        val provider = router.resolve(source)
        handle = provider.openInput(source)
        val probed = probe.probe(handle)
        val selected = selectionPolicy.select(probed.report, projectDefault = defaultEncoding)
        val encodingId = selected.encoding ?: return@withLock DocumentOpenResult.Rejected(
          "Encoding requires user confirmation: ${selected.reason}",
        )
        val charset = java.nio.charset.Charset.forName(encodingId.canonicalName)
        val bom = probed.report.detectedBom
        val metadata = com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata(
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
        )
        val result = loader.load(
          DocumentLoadPlan(source, handle, encodingId, charset, bom, options),
          metadata,
        )
        handle = null
        DocumentOpenResult.Opened(result.document)
      } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
      } catch (failure: DocumentIoFailure) {
        DocumentOpenResult.Rejected(failure.message ?: "Document I/O rejected")
      } catch (failure: Throwable) {
        DocumentOpenResult.Failed(failure)
      } finally {
        handle?.close()
        if (!lock.hasQueuedThreads()) locks.remove(source.uri.toString(), lock)
      }
    }
  }
}