package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Bounded, in-process broadcast hub for discrete editor-domain facts.
 *
 * The hub owns no session, document, collector or coroutine scope. Callers own collection jobs.
 * Publication is serialized by the SharedFlow implementation; envelope sequence numbers are
 * allocated atomically and therefore remain unique and strictly increasing in allocation order.
 * Under concurrent publication, sequence order is the order in which envelopes are allocated,
 * not a promise that independent producer coroutines complete in that same order.
 *
 * Events are not durable. With no subscribers, replay is zero and accepted events are discarded.
 * Overflow behavior is explicit and bounded by [extraBufferCapacity] and [onBufferOverflow].
 * A publish already admitted before close races may complete; calls beginning after close are
 * rejected. Existing collectors remain active and are caller-owned.
 */
class EditorEventHub(
  extraBufferCapacity: Int = DEFAULT_BUFFER_CAPACITY,
  onBufferOverflow: BufferOverflow = BufferOverflow.SUSPEND,
  private val clockEpochMillis: () -> Long = System::currentTimeMillis,
) : EditorEventBus {

  init {
    require(extraBufferCapacity > 0) { "extraBufferCapacity must be positive" }
  }

  private val closed = AtomicBoolean(false)
  private val sequence = AtomicLong(0L)

  private val mutableEvents = MutableSharedFlow<EditorEventEnvelope>(
    replay = 0,
    extraBufferCapacity = extraBufferCapacity,
    onBufferOverflow = onBufferOverflow,
  )

  override val events: SharedFlow<EditorEventEnvelope> = mutableEvents.asSharedFlow()

  override suspend fun publish(event: EditorDomainEvent): Boolean {
    if (closed.get()) return false
    val envelope = newEnvelope(event) ?: return false
    mutableEvents.emit(envelope)
    return true
  }

  override fun tryPublish(event: EditorDomainEvent): Boolean {
    if (closed.get()) return false
    val envelope = newEnvelope(event) ?: return false
    return mutableEvents.tryEmit(envelope)
  }

  override fun eventsFor(documentId: DocumentId): Flow<EditorEventEnvelope> =
    events.filter { it.event.documentId == documentId }

  private fun newEnvelope(event: EditorDomainEvent): EditorEventEnvelope? {
    if (closed.get()) return null
    val next = sequence.updateAndGet { current ->
      check(current < Long.MAX_VALUE) { "Editor event sequence exhausted" }
      current + 1L
    }
    val timestamp = clockEpochMillis()
    require(timestamp >= 0L) { "clockEpochMillis must return a non-negative epoch timestamp" }
    return EditorEventEnvelope(next, timestamp, event)
  }

  override fun close() {
    closed.set(true)
  }

  companion object {
    const val DEFAULT_BUFFER_CAPACITY: Int = 64
  }
}
