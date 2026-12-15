package com.zerostudio.idea.flow.event.editor.change
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
/** Serializes application. Cursor advances only after the atomic applier succeeds. */
public class DocumentChangeProcessor(
 private val documentId: DocumentId, initial: DocumentCursor = DocumentCursor.Initial,
 private val applier: DocumentChangeApplier,
) {
 private val mutex = Mutex()
 private val mutableCursor = MutableStateFlow(initial)
 public val cursor: StateFlow<DocumentCursor> = mutableCursor.asStateFlow()
 public suspend fun process(change: DocumentChange): ProcessingResult = mutex.withLock {
  if (change.documentId != documentId) return@withLock ProcessingResult.WrongDocument(mutableCursor.value)
  when (val v = DocumentVersionValidator.validate(mutableCursor.value, change)) {
   DocumentVersionValidator.Result.Accept -> {
    applier.applyAtomically(change)
    mutableCursor.value = DocumentCursor(change.afterRevision, change.sequence)
    ProcessingResult.Applied(mutableCursor.value)
   }
   DocumentVersionValidator.Result.Duplicate -> ProcessingResult.Duplicate(mutableCursor.value)
   is DocumentVersionValidator.Result.SequenceGap -> ProcessingResult.ResyncRequired(mutableCursor.value, GapReason.SEQUENCE_GAP)
   is DocumentVersionValidator.Result.RevisionMismatch -> ProcessingResult.ResyncRequired(mutableCursor.value, GapReason.REVISION_MISMATCH)
   is DocumentVersionValidator.Result.InvalidRevisionStep -> ProcessingResult.Rejected(mutableCursor.value, GapReason.INVALID_REVISION_STEP)
  }
 }
 public suspend fun process(batch: DocumentChangeBatch): ProcessingResult = mutex.withLock {
  if (batch.first.documentId != documentId) return@withLock ProcessingResult.WrongDocument(mutableCursor.value)
  var next = mutableCursor.value
  for (change in batch.changes) {
   when (DocumentVersionValidator.validate(next, change)) {
    DocumentVersionValidator.Result.Accept -> next = DocumentCursor(change.afterRevision, change.sequence)
    DocumentVersionValidator.Result.Duplicate -> return@withLock ProcessingResult.Duplicate(mutableCursor.value)
    is DocumentVersionValidator.Result.SequenceGap, is DocumentVersionValidator.Result.RevisionMismatch ->
     return@withLock ProcessingResult.ResyncRequired(mutableCursor.value, GapReason.BATCH_GAP)
    is DocumentVersionValidator.Result.InvalidRevisionStep ->
     return@withLock ProcessingResult.Rejected(mutableCursor.value, GapReason.INVALID_REVISION_STEP)
   }
  }
  applier.applyBatchAtomically(batch)
  mutableCursor.value = next
  ProcessingResult.Applied(next)
 }
 public enum class GapReason { SEQUENCE_GAP, REVISION_MISMATCH, BATCH_GAP, INVALID_REVISION_STEP }
 public sealed interface ProcessingResult {
  public data class Applied(public val cursor: DocumentCursor) : ProcessingResult
  public data class Duplicate(public val cursor: DocumentCursor) : ProcessingResult
  public data class WrongDocument(public val cursor: DocumentCursor) : ProcessingResult
  public data class ResyncRequired(public val cursor: DocumentCursor, public val reason: GapReason) : ProcessingResult
  public data class Rejected(public val cursor: DocumentCursor, public val reason: GapReason) : ProcessingResult
 }
}
public interface DocumentChangeApplier {
 public suspend fun applyAtomically(change: DocumentChange)
 public suspend fun applyBatchAtomically(batch: DocumentChangeBatch)
}