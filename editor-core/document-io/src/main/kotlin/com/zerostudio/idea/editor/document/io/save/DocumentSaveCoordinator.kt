package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

  fun saveHandler(initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata): DocumentSaveHandler =
    DocumentSaveHandler { snapshot -> saveSnapshot(snapshot, initial) }

  suspend fun save(
    document: EditorDocument,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult {
    val lock = locks.computeIfAbsent(document.id.value) { Mutex() }
    return lock.withLock {
      val initial = metadataStore.get(document.id)
        ?: return@withLock SaveResult.Failed(IllegalStateException("Document I/O metadata is unavailable"))
      val snapshot = document.snapshot()
      try {
        val source = DocumentSource(initial.resource.uri, initial.resource.displayName, initial.resource.mimeType)
        val result = persist(snapshot, initial, source, options, checkSourceConflict = true)
        if (result is SaveResult.Saved) document.history.markSaved(snapshot.version)
        result
      } finally {
        snapshot.close()
      }
    }
  }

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
        val sameSource = destination.uri.normalize() == initial.resource.uri.normalize()
        val saved = persist(snapshot, initial, destination, options, checkSourceConflict = sameSource)
        if (saved is SaveResult.Saved) document.history.markSaved(snapshot.version)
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
    val lock = locks.computeIfAbsent(snapshot.documentId.value) { Mutex() }
    return lock.withLock {
      val source = DocumentSource(initial.resource.uri, initial.resource.displayName, initial.resource.mimeType)
      persist(snapshot, metadataStore.get(snapshot.documentId) ?: initial, source, options, checkSourceConflict = true)
    }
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
      val baseCharset = encodings.charset(targetId) ?: runCatching { Charset.forName(targetId.canonicalName) }.getOrElse {
        throw DocumentIoFailure.CorruptData("Target charset is unavailable: ${targetId.canonicalName}", it)
      }
      val targetBom = if (options.preserveOriginalBom) initial.encoding.sourceBom else initial.encoding.outputBom
      val expectedBom = BomCodec.defaultFor(baseCharset)
      if (targetBom != TextBom.NONE && targetBom != expectedBom) {
        throw DocumentIoFailure.CorruptData("BOM ${targetBom.name} does not match target charset ${baseCharset.name()}")
      }
      val outputBom = targetBom
      val charset = BomCodec.effectiveCharset(baseCharset, outputBom)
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
      val result = withContext(Dispatchers.IO) { saver.save(snapshot, output, plan) }
      output = null
      metadataStore.update(snapshot.documentId) { it.copy(resource = result.outputMetadata) }
      return SaveResult.Saved(result.snapshotVersion)
    } catch (cancelled: CancellationException) {
      output?.let { runCatching { it.abort() } }
      throw cancelled
    } catch (failure: Throwable) {
      output?.let { runCatching { it.abort() } }
      return SaveResult.Failed(failure)
    }
  }

}