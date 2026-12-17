package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.CommittedDocumentTransaction
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionListener
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.flow.event.contracts.common.DocumentId as FlowDocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId as FlowEditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.editor.api.CommittedDocumentTransactionSource
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.editor.model.CommitOrigin
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.model.TextEditDescriptor
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.filter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bridges the authoritative EditorDocument post-commit callback to the Flow Event transaction API.
 *
 * The listener is registered before [initialRevision] is sampled. A commit racing with that sample
 * is buffered and filtered as already included in the initial cursor; commits after the sample are
 * delivered in order. The owner must initialize its DocumentChangeStream at [initialRevision] and
 * supply a StreamGeneration that is newer than any retired producer for this document.
 *
 * Callback buffering is finite. Overflow closes the source with an explicit failure so the owner
 * can replace the stream and request snapshot recovery; a committed transaction is never silently
 * dropped and treated as a successful continuous stream.
 */
public class EditorDocumentCommittedTransactionSource(
  private val document: EditorDocument,
  public val streamGeneration: StreamGeneration,
  private val projectId: ProjectId? = null,
  private val bufferCapacity: Int = DEFAULT_BUFFER_CAPACITY,
) : CommittedDocumentTransactionSource, AutoCloseable {
  private val channel: Channel<CommittedTransactionInput>
  private val closed = AtomicBoolean(false)
  private val started = AtomicBoolean(false)
  private val registration: CommittedDocumentTransactionSubscription

  public val documentId: com.zerostudio.idea.editor.api.model.DocumentId
    get() = document.id

  public val initialRevision: DocumentRevision
  public val initialSequence: DocumentSequence
    get() = DocumentSequence(initialRevision.value)

  init {
    require(document.id.value.length <= 256) { "DocumentId must be at most 256 characters" }
    require(bufferCapacity in 1..MAX_BUFFER_CAPACITY)
    channel = Channel(bufferCapacity)
    registration = document.addCommittedTransactionListener(
      CommittedDocumentTransactionListener { committed ->
        if (!closed.get()) {
          try {
            val input = toInput(committed)
            val result = channel.trySend(input)
            if (result.isFailure && !closed.get()) {
              channel.close(
                CommittedTransactionBufferOverflowException(
                  documentId = document.id.value,
                  committedRevision = committed.newVersion.value,
                  capacity = bufferCapacity,
                ),
              )
            }
          } catch (failure: Exception) {
            channel.close(failure)
          }
        }
      },
    )
    initialRevision = try {
      DocumentRevision(document.version.value)
    } catch (failure: Throwable) {
      registration.close()
      channel.close(failure)
      throw failure
    }
  }

  override fun committedTransactions(): Flow<CommittedTransactionInput> {
    check(started.compareAndSet(false, true)) {
      "A document committed-transaction source can only be collected once"
    }
    return channel.consumeAsFlow().filter { it.afterRevision.value > initialRevision.value }
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      registration.close()
      channel.close()
    }
  }

  private fun toInput(transaction: CommittedDocumentTransaction): CommittedTransactionInput {
    val inlineEdits = ArrayList<TextEditDescriptor>(minOf(transaction.edits.size, EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_CHANGE))
    var totalInlineBytes = 0L
    var requiresSnapshot = transaction.isFullReplacement ||
      transaction.edits.size > EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_CHANGE ||
      transaction.changedRangesAfterCommit.size > EditorPayloadLimits.MAX_CHANGED_RANGES_PER_CHANGE

    if (!requiresSnapshot) {
      for (edit in transaction.edits) {
        val insertedBytes = utf8ByteLength(edit.replacement)
        if (
          insertedBytes > EditorPayloadLimits.MAX_INLINE_REPLACEMENT_BYTES ||
          totalInlineBytes > EditorPayloadLimits.MAX_INLINE_CHANGE_BYTES - insertedBytes
        ) {
          requiresSnapshot = true
          break
        }
        totalInlineBytes += insertedBytes
        inlineEdits += TextEditDescriptor(
          range = TextByteRange(edit.range.start.byteOffset, edit.range.end.byteOffset),
          insertedByteLength = insertedBytes,
          inlineReplacement = edit.replacement.takeIf { it.isNotEmpty() },
        )
      }
    }

    val mappedRanges = if (requiresSnapshot) {
      emptyList()
    } else {
      transaction.changedRangesAfterCommit.map { range ->
        TextByteRange(range.start.byteOffset, range.end.byteOffset)
      }
    }

    return CommittedTransactionInput(
      documentId = FlowDocumentId(transaction.documentId.value),
      projectId = projectId,
      streamGeneration = streamGeneration,
      sequence = DocumentSequence(transaction.newVersion.value),
      beforeRevision = DocumentRevision(transaction.previousVersion.value),
      afterRevision = DocumentRevision(transaction.newVersion.value),
      transactionId = TransactionId(transaction.transactionId),
      operationId = transaction.operationId?.let(::OperationId),
      sourceEditorInstanceId = transaction.sourceEditorInstanceId?.value?.let(::FlowEditorInstanceId),
      origin = transaction.origin.toCommitOrigin(),
      edits = if (requiresSnapshot) emptyList() else inlineEdits,
      changedRangesAfterCommit = mappedRanges,
      isFullReplacement = requiresSnapshot,
    )
  }

  private fun EditOrigin.toCommitOrigin(): CommitOrigin = when (this) {
    EditOrigin.USER -> CommitOrigin.USER
    EditOrigin.FORMATTER -> CommitOrigin.FORMATTER
    EditOrigin.COMPLETION -> CommitOrigin.COMPLETION
    EditOrigin.CODE_ACTION -> CommitOrigin.CODE_ACTION
    EditOrigin.REFACTORING -> CommitOrigin.REFACTORING
    EditOrigin.UNDO_REDO -> CommitOrigin.UNDO_REDO
    EditOrigin.EXTERNAL_CHANGE -> CommitOrigin.EXTERNAL_CHANGE
    EditOrigin.SYSTEM -> CommitOrigin.SYSTEM
  }

  private fun utf8ByteLength(value: String): Long {
    var bytes = 0L
    var index = 0
    while (index < value.length) {
      val current = value[index]
      when {
        current.code < 0x80 -> bytes = Math.addExact(bytes, 1L)
        current.code < 0x800 -> bytes = Math.addExact(bytes, 2L)
        Character.isHighSurrogate(current) -> {
          if (index + 1 < value.length && Character.isLowSurrogate(value[index + 1])) {
            bytes = Math.addExact(bytes, 4L)
            index++
          } else {
            bytes = Math.addExact(bytes, 1L)
          }
        }
        Character.isLowSurrogate(current) -> bytes = Math.addExact(bytes, 1L)
        else -> bytes = Math.addExact(bytes, 3L)
      }
      index++
    }
    return bytes
  }

  public companion object {
    public const val DEFAULT_BUFFER_CAPACITY: Int = 64
    public const val MAX_BUFFER_CAPACITY: Int = 4_096
  }
}

public class CommittedTransactionBufferOverflowException(
  documentId: String,
  committedRevision: Long,
  capacity: Int,
) : IllegalStateException(
  "Committed transaction callback buffer overflow for document '$documentId' " +
    "at revision $committedRevision (capacity=$capacity); snapshot resynchronization is required",
)
