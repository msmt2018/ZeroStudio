package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditDeltaTransformer
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextAnchorAffinity
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Serializes document revision bookkeeping and atomic edits against the authoritative Piece Tree.
 *
 * This is the document-model transaction boundary: expectedVersion admission, byte-range
 * preflight, UTF-8 scalar/line-terminator boundary validation, storage commit, revision advancement
 * and dirty-state advancement happen as one serialized operation. PieceTreeDocumentBuffer remains
 * the only text store and performs the actual atomic mutation under its own write lock.
 *
 * The injected storage remains caller-owned. This coordinator does not close it and does not
 * publish events while holding its transaction lock; the owner publishes the returned committed
 * EditResult through DocumentChangePublisher after apply() returns.
 */
internal class DocumentTransactionCoordinator(
  private val documentId: DocumentId,
  private val storage: PieceTreeDocumentBuffer,
  initialGeneration: Long = 0L,
  initiallySaved: Boolean = true,
  isReadOnly: Boolean = false,
) : AutoCloseable {

  private val lock = ReentrantLock()
  private val initialVersion = DocumentVersion(storage.version.toLong())
  private val dirtyTracker = DocumentDirtyTracker(
    initialVersion = initialVersion,
    initiallySaved = initiallySaved,
  )
  private var revision = DocumentRevisionState.initial(
    documentId = documentId,
    version = initialVersion,
    generation = initialGeneration,
    isReadOnly = isReadOnly,
    initiallySaved = initiallySaved,
  )
  private var closed = false

  val state: DocumentRevisionState
    get() = lock.withLock {
      ensureOpen()
      revision.copy(savedVersion = dirtyTracker.savepointVersion)
    }

  fun apply(transaction: EditTransaction): EditApplyResult {
    return lock.withLock {
      if (closed) return EditApplyResult.Rejected("Document transaction coordinator is closed")

      val currentVersion = revision.version
      if (transaction.expectedVersion != currentVersion) {
        return EditApplyResult.VersionConflict(transaction.expectedVersion, currentVersion)
      }
      if (revision.isReadOnly) return EditApplyResult.Rejected("Document is read-only")

      try {
        val storageVersion = DocumentVersion(storage.version.toLong())
        if (storageVersion != currentVersion) {
          return EditApplyResult.VersionConflict(transaction.expectedVersion, storageVersion)
        }

        val storageExpectedVersion = Math.toIntExact(transaction.expectedVersion.value)
        val bridge = DocumentCoordinateBridge(documentId, storage)
        transaction.edits.forEach { edit ->
          bridge.toPieceTreeRange(transaction.expectedVersion, edit.range)
          requireWellFormedUtf16(edit.replacement)
        }

        val postCommitRanges = postCommitRanges(transaction)
        val receipt = storage.applyByteEdits(storageExpectedVersion, transaction.edits)
          ?: return EditApplyResult.VersionConflict(
            transaction.expectedVersion,
            DocumentVersion(storage.version.toLong()),
          )

        val committedVersion = DocumentVersion(receipt.version.toLong())
        check(committedVersion.value > currentVersion.value) {
          "Piece Tree accepted an edit without advancing its document version"
        }
        dirtyTracker.onCommitted(committedVersion)
        revision = revision.withCommittedVersion(committedVersion)
          .copy(savedVersion = dirtyTracker.savepointVersion)

        EditApplyResult.Applied(
          EditResult(
            documentId = documentId,
            previousVersion = currentVersion,
            newVersion = committedVersion,
            changedRanges = postCommitRanges,
          ),
        )
      } catch (invalid: IllegalArgumentException) {
        EditApplyResult.Rejected(invalid.message ?: "Invalid document transaction")
      } catch (overflow: ArithmeticException) {
        EditApplyResult.Rejected(overflow.message ?: "Document coordinate exceeds Piece Tree range")
      } catch (stale: IllegalStateException) {
        val actualVersion = runCatching { DocumentVersion(storage.version.toLong()) }.getOrNull()
        if (actualVersion != null && actualVersion != currentVersion) {
          EditApplyResult.VersionConflict(transaction.expectedVersion, actualVersion)
        } else {
          EditApplyResult.Failed(stale)
        }
      } catch (failure: Exception) {
        EditApplyResult.Failed(failure)
      }
    }
  }

  /**
   * Records completion of an asynchronous save for the exact captured snapshot version.
   * A completion from an earlier lifecycle generation is ignored even if its version number
   * happens to match the replacement document.
   */
  fun onSaveCompleted(
    persistedVersion: DocumentVersion,
    capturedGeneration: Long,
  ): SaveCompletion {
    return lock.withLock {
      if (closed) return SaveCompletion.COORDINATOR_CLOSED
      if (capturedGeneration != revision.generation) return SaveCompletion.STALE_GENERATION
      val result = try {
        dirtyTracker.onSaveCompleted(persistedVersion)
      } catch (_: IllegalArgumentException) {
        return SaveCompletion.INVALID_FUTURE_VERSION
      }
      revision = revision.copy(savedVersion = dirtyTracker.savepointVersion)
      when (result) {
        DocumentDirtyTracker.SavepointResult.CURRENT_VERSION_SAVED -> SaveCompletion.CURRENT_VERSION_SAVED
        DocumentDirtyTracker.SavepointResult.OLDER_VERSION_SAVED_DOCUMENT_STILL_DIRTY ->
          SaveCompletion.OLDER_VERSION_SAVED
        DocumentDirtyTracker.SavepointResult.IGNORED_STALE_SAVE -> SaveCompletion.IGNORED_STALE_SAVE
      }
    }
  }

  /**
   * Starts a new lifecycle incarnation after an authoritative reload/replacement. The caller must
   * first fence/cancel all work from the old generation and update the storage to the replacement.
   */
  fun resetAfterReplacement(
    replacementVersion: DocumentVersion = DocumentVersion(storage.version.toLong()),
    nextGeneration: Long,
    initiallySaved: Boolean,
    isReadOnly: Boolean = revision.isReadOnly,
  ): Boolean = lock.withLock {
    ensureOpen()
    require(nextGeneration > revision.generation) {
      "Replacement generation must advance monotonically"
    }
    require(replacementVersion == DocumentVersion(storage.version.toLong())) {
      "Replacement revision must match the current Piece Tree version"
    }
    dirtyTracker.resetAfterReplacement(replacementVersion, initiallySaved)
    revision = revision.copy(
      version = replacementVersion,
      generation = nextGeneration,
      savedVersion = dirtyTracker.savepointVersion,
      isReadOnly = isReadOnly,
    )
    true
  }

  fun onExternalRevisionChanged(nextExternalRevision: Long): DocumentRevisionState = lock.withLock {
    ensureOpen()
    revision = revision.withExternalRevision(nextExternalRevision)
    revision
  }

  override fun close() {
    lock.withLock { closed = true }
  }

  private fun ensureOpen() {
    check(!closed) { "Document transaction coordinator is closed" }
  }

  private fun postCommitRanges(transaction: EditTransaction): List<TextRange> {
    val transformer = EditDeltaTransformer(transaction.edits)
    return transaction.edits.map { edit ->
      val newStart = transformer.map(
        edit.range.start,
        TextAnchorAffinity.BEFORE_INSERTION,
      )
      val insertedBytes = utf8Length(edit.replacement)
      TextRange(newStart, TextOffset(Math.addExact(newStart.byteOffset, insertedBytes)))
    }
  }

  private fun requireWellFormedUtf16(text: String) {
    var index = 0
    while (index < text.length) {
      when {
        text[index].isHighSurrogate() -> {
          require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            "Replacement contains an unpaired UTF-16 high surrogate"
          }
          index += 2
        }
        text[index].isLowSurrogate() -> throw IllegalArgumentException(
          "Replacement contains an unpaired UTF-16 low surrogate",
        )
        else -> index++
      }
    }
  }

  private fun utf8Length(text: String): Long {
    var bytes = 0L
    var index = 0
    while (index < text.length) {
      val first = text[index]
      val codePoint = when {
        first.isHighSurrogate() -> Character.toCodePoint(first, text[index + 1])
        else -> first.code
      }
      bytes = Math.addExact(
        bytes,
        when {
          codePoint <= 0x7F -> 1L
          codePoint <= 0x7FF -> 2L
          codePoint <= 0xFFFF -> 3L
          else -> 4L
        },
      )
      index += if (codePoint > 0xFFFF) 2 else 1
    }
    return bytes
  }

  enum class SaveCompletion {
    CURRENT_VERSION_SAVED,
    OLDER_VERSION_SAVED,
    IGNORED_STALE_SAVE,
    STALE_GENERATION,
    INVALID_FUTURE_VERSION,
    COORDINATOR_CLOSED,
  }
}
