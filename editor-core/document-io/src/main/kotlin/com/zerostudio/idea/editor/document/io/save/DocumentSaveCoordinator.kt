package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.DocumentSaveOptions
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.encoding.TextEncodingRegistry
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.encoding.BomCodec
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.document.io.provider.ProviderIdentityNormalizer
import com.zerostudio.idea.editor.document.io.recovery.RecoveryCleanupCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DocumentSaveCoordinator(
  private val router: DefaultDocumentProviderRouter,
  private val encodings: TextEncodingRegistry,
  private val metadataStore: DocumentIoMetadataStore,
  private val saver: StreamingDocumentSaver = StreamingDocumentSaver(),
  private val conflictDetector: SaveConflictDetector = SaveConflictDetector(),
  private val recoveryCleanup: RecoveryCleanupCoordinator? = null,
  private val operationRegistry: SaveOperationRegistry = SaveOperationRegistry(),
  private val writeDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private class LockEntry {
    val mutex = Mutex()
    val users = AtomicInteger(0)
  }
  private val locks = ConcurrentHashMap<String, LockEntry>()

  fun saveHandler(initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata): DocumentSaveHandler =
    DocumentSaveHandler { snapshot -> saveSnapshot(snapshot, initial) }

  suspend fun save(
    document: EditorDocument,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult = withDocumentLock(document.id.value) {
    val initial = metadataStore.get(document.id)
      ?: return@withDocumentLock SaveResult.Failed(IllegalStateException("Document I/O metadata is unavailable"))
    val snapshot = document.snapshot()
    try {
      val source = DocumentSource(initial.resource.uri, initial.resource.displayName, initial.resource.mimeType)
      val result = persist(snapshot, initial, source, options, checkSourceConflict = true)
      if (result is SaveResult.Saved) {
        document.history.markSaved(snapshot.version)
        runCatching { recoveryCleanup?.afterDurableSave(snapshot.version, document.version) }
      }
      result
    } finally {
      snapshot.close()
    }
  }

  suspend fun saveAs(
    document: EditorDocument,
    destination: DocumentSource,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult = withDocumentLock(document.id.value) {
    val initial = metadataStore.get(document.id)
      ?: return@withDocumentLock SaveResult.Failed(IllegalStateException("Document I/O metadata is unavailable"))
    val snapshot = document.snapshot()
    try {
      val sameSource = ProviderIdentityNormalizer.normalize(destination.uri) ==
        ProviderIdentityNormalizer.normalize(initial.resource.uri)
      val saved = persist(snapshot, initial, destination, options, checkSourceConflict = sameSource)
      if (saved is SaveResult.Saved) {
        document.history.markSaved(snapshot.version)
        runCatching { recoveryCleanup?.afterDurableSave(snapshot.version, document.version) }
      }
      saved
    } finally {
      snapshot.close()
    }
  }

  suspend fun saveSnapshot(
    snapshot: DocumentSnapshot,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
    options: DocumentSaveOptions = DocumentSaveOptions(),
  ): SaveResult = withDocumentLock(snapshot.documentId.value) {
    val current = metadataStore.get(snapshot.documentId) ?: initial
    val source = DocumentSource(current.resource.uri, current.resource.displayName, current.resource.mimeType)
    persist(snapshot, current, source, options, checkSourceConflict = true)
  }

  private suspend fun <T> withDocumentLock(documentId: String, block: suspend () -> T): T {
    val entry = locks.compute(documentId) { _, existing ->
      (existing ?: LockEntry()).also { it.users.incrementAndGet() }
    }!!
    try {
      return entry.mutex.withLock { block() }
    } finally {
      if (entry.users.decrementAndGet() == 0) locks.remove(documentId, entry)
    }
  }

  private suspend fun persist(
    snapshot: DocumentSnapshot,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
    destination: DocumentSource,
    options: DocumentSaveOptions,
    checkSourceConflict: Boolean,
  ): SaveResult = operationRegistry.withTarget(ProviderIdentityNormalizer.normalize(destination)) {
    persistUnlocked(snapshot, initial, destination, options, checkSourceConflict)
  }

  private suspend fun persistUnlocked(
    snapshot: DocumentSnapshot,
    initial: com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata,
    destination: DocumentSource,
    options: DocumentSaveOptions,
    checkSourceConflict: Boolean,
  ): SaveResult {
    var output: com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle? = null
    try {
      val provider = router.resolve(destination)
      OutputCommitCapabilityPolicy.validate(
        provider.capabilities(destination),
        if (options.atomicReplace) OutputCommitCapabilityPolicy.Mode.STRICT_ATOMIC
        else OutputCommitCapabilityPolicy.Mode.EXPLICIT_NON_ATOMIC,
      )
      if (checkSourceConflict) {
        val checkpoint = SaveVersionCheckpoint(
          snapshot.version,
          initial.resource.providerRevision,
          initial.resource.uri.toString(),
          initial.resource.byteLength,
          initial.resource.modifiedAtMillis,
        )
        val observed = provider.metadata(destination)
        if (conflictDetector.hasConflict(checkpoint, observed)) {
          return SaveResult.Conflict(snapshot.version)
        }
      }
      val targetId = if (options.preserveOriginalEncoding) initial.encoding.sourceEncoding else initial.encoding.outputEncoding
      val baseCharset = encodings.charset(targetId) ?: runCatching { Charset.forName(targetId.canonicalName) }.getOrElse {
        throw DocumentIoFailure.CorruptData("Target charset is unavailable: ${targetId.canonicalName}", it)
      }
      val targetBom = if (options.preserveOriginalBom) initial.encoding.sourceBom else initial.encoding.outputBom
      val expectedBom = BomCodec.defaultFor(baseCharset)
      if (targetBom != com.zerostudio.idea.editor.api.model.TextBom.NONE && targetBom != expectedBom) {
        throw DocumentIoFailure.CorruptData("BOM ${targetBom.name} does not match target charset ${baseCharset.name()}")
      }
      val outputBom = targetBom
      val charset = BomCodec.effectiveCharset(baseCharset, outputBom)
      val outputHandle = provider.openOutput(destination, options.atomicReplace)
      output = outputHandle
      val dominant = listOf(
        LineEndingKind.CRLF to (initial.lineEndingCounts["CRLF"] ?: 0L),
        LineEndingKind.LF to (initial.lineEndingCounts["LF"] ?: 0L),
        LineEndingKind.CR to (initial.lineEndingCounts["CR"] ?: 0L),
      ).maxByOrNull { it.second }?.takeIf { it.second > 0L }?.first ?: LineEndingKind.LF
      val plan = DocumentSerializationPlan(
        charset = charset,
        bom = outputBom,
        lineEndingMap = initial.lineEndingMap.takeIf { options.preserveMixedLineEndings && initial.preserveMixedLineEndings },
        defaultLineEnding = dominant,
        insertFinalNewline = options.insertFinalNewline,
        trimTrailingWhitespace = options.trimTrailingWhitespace,
      )
      val result = withContext(writeDispatcher) { saver.save(snapshot, outputHandle, plan) }
      output = null
      // Invalidate open-time SHA-256 fingerprint after write so external-change monitor does not
      // raise a false conflict comparing old open bytes against the newly committed output.
      val updatedEncoding = initial.encoding.copy(
        sourceEncoding = targetId,
        outputEncoding = targetId,
        sourceBom = outputBom,
        outputBom = outputBom,
      )
      val updated = metadataStore.update(snapshot.documentId) { current ->
        current.copy(
          resource = result.outputMetadata,
          encoding = updatedEncoding,
          detectedBom = outputBom,
          sourceFingerprintSha256 = null,
          sourceFingerprintBytes = null,
        )
      }
      if (!updated) {
        metadataStore.put(
          snapshot.documentId,
          initial.copy(
            resource = result.outputMetadata,
            encoding = updatedEncoding,
            detectedBom = outputBom,
            sourceFingerprintSha256 = null,
            sourceFingerprintBytes = null,
          ),
        )
      }
      return SaveResult.Saved(result.snapshotVersion)
    } catch (cancelled: CancellationException) {
      output?.let { runCatching { it.abort() } }
      throw cancelled
    } catch (conflict: DocumentIoFailure.RevisionConflict) {
      output?.let { runCatching { it.abort() } }
      return SaveResult.Conflict(snapshot.version)
    } catch (failure: Exception) {
      output?.let { runCatching { it.abort() } }
      return SaveResult.Failed(failure)
    } catch (fatal: Throwable) {
      output?.let { runCatching { it.abort() } }
      throw fatal
    }
  }
}