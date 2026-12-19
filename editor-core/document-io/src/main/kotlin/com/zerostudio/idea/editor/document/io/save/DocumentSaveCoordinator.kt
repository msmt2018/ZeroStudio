package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSaveOptions
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.encoding.BomCodec
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.api.encoding.TextEncodingRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap

class DocumentSaveCoordinator(
  private val router: DefaultDocumentProviderRouter,
  private val encodings: TextEncodingRegistry,
  private val metadataStore: DocumentIoMetadataStore,
  private val saver: StreamingDocumentSaver = StreamingDocumentSaver(),
  private val conflictDetector: SaveConflictDetector = SaveConflictDetector(),
) {
  private val locks = ConcurrentHashMap<String, Mutex>()

  suspend fun save(document: EditorDocument): SaveResult = document.save()

  suspend fun saveAs(
    document: EditorDocument,
    destination: DocumentSource,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult {
    val lock = locks.computeIfAbsent(document.id.value) { Mutex() }
    return lock.withLock {
      val initial = metadataStore.get(document.id)
        ?: return@withLock SaveResult.Failed(IllegalStateException("Document I/O metadata is unavailable"))
      val snapshot = document.snapshot()
      try {
        val saved = persist(snapshot, initial, destination, options, checkSourceConflict = false)
        if (saved is SaveResult.Saved) {
          metadataStore.put(document.id, initial.copy(resource = savedResource(destination, initial)))
          document.history.markSaved(snapshot.version)
        }
        saved
      } finally {
        snapshot.close()
      }
    }
  }

  suspend fun saveSnapshot(
    snapshot: DocumentSnapshot,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult {
    val source = DocumentSource(initial.resource.uri, initial.resource.displayName, initial.resource.mimeType)
    return persist(snapshot, initial, source, options, checkSourceConflict = true)
  }

  private suspend fun persist(
    snapshot: DocumentSnapshot,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
    destination: DocumentSource,
    options: DocumentSaveOptions,
    checkSourceConflict: Boolean,
  ): SaveResult {
    var output: com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle? = null
    try {
      val provider = router.resolve(destination)
      if (checkSourceConflict) {
        val checkpoint = SaveVersionCheckpoint(snapshot.version, initial.resource.providerRevision, initial.resource.uri.toString())
        val observed = runCatching { provider.metadata(destination) }.getOrNull()
        if (observed != null && conflictDetector.hasConflict(checkpoint, observed)) {
          return SaveResult.Conflict(snapshot.version)
        }
      }
      val targetId = if (options.preserveOriginalEncoding) initial.encoding.sourceEncoding else initial.encoding.outputEncoding
      val charset = encodings.charset(targetId) ?: runCatching { Charset.forName(targetId.canonicalName) }.getOrElse {
        throw DocumentIoFailure.CorruptData("Target charset is unavailable: ${targetId.canonicalName}", it)
      }
      val targetBom = if (options.preserveOriginalBom) initial.encoding.sourceBom else initial.encoding.outputBom
      val outputBom = if (BomCodec.byteLength(targetBom) > 0 && !supportsBom(charset)) {
        throw DocumentIoFailure.CorruptData("BOM is not supported by target charset ${charset.name()}")
      } else targetBom
      output = provider.openOutput(destination, options.atomicReplace)
      val dominant = initial.lineEndingMap.runs.maxByOrNull { it.lineCount }?.kind ?: LineEndingKind.LF
      val plan = DocumentSerializationPlan(
        charset = charset,
        bom = outputBom,
        lineEndingMap = initial.lineEndingMap.takeIf { options.preserveMixedLineEndings },
        defaultLineEnding = dominant,
        insertFinalNewline = options.insertFinalNewline,
        trimTrailingWhitespace = options.trimTrailingWhitespace,
      )
      val result = saver.save(snapshot, output, plan)
      output = null
      return SaveResult.Saved(result.snapshotVersion)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Throwable) {
      output?.let { runCatching { it.abort() } }
      return SaveResult.Failed(failure)
    }
  }

  private suspend fun savedResource(
    destination: DocumentSource,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
  ): com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata {
    val provider = router.resolve(destination)
    return provider.metadata(destination)
  }

  private fun supportsBom(charset: Charset): Boolean {
    val name = charset.name().uppercase()
    return name.startsWith("UTF-8") || name.startsWith("UTF-16") || name.startsWith("UTF-32")
  }
}