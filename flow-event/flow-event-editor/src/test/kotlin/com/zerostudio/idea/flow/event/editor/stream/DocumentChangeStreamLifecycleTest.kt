package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentConsumerId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentChangeStreamLifecycleTest {

  private val documentId = DocumentId("document:stream-lifecycle")

  @Test
  fun immediateCloseCompletesEveryAttachedCollector() = runBlocking {
    val stream = newStream()
    val first = register(stream, "consumer:first")
    val second = register(stream, "consumer:second")

    val firstEvents = async(start = CoroutineStart.UNDISPATCHED) {
      stream.events(first).toList()
    }
    val secondEvents = async(start = CoroutineStart.UNDISPATCHED) {
      stream.events(second).toList()
    }

    assertEquals(2, stream.state.value.activeSubscriberCount)
    assertTrue(stream.close(DocumentStreamClosePolicy.IMMEDIATE))

    withTimeout(1_000L) {
      firstEvents.await()
      secondEvents.await()
    }
    assertEquals(DocumentStreamLifecycle.CLOSED, stream.state.value.lifecycle)
    assertEquals(0, stream.state.value.activeSubscriberCount)
  }

  @Test
  fun repeatedImmediateCloseReturnsCompletedResult() = runBlocking {
    val stream = newStream()

    assertTrue(stream.close(DocumentStreamClosePolicy.IMMEDIATE))
    assertTrue(stream.close(DocumentStreamClosePolicy.DRAIN))
    assertEquals(DocumentStreamLifecycle.CLOSED, stream.state.value.lifecycle)
  }

  @Test
  fun drainCloseRetiresReservationsThatNeverAttached() = runBlocking {
    val stream = newStream()
    register(stream, "consumer:reserved")

    assertTrue(stream.close(DocumentStreamClosePolicy.DRAIN))
    assertEquals(DocumentStreamLifecycle.CLOSED, stream.state.value.lifecycle)
    assertEquals(0, stream.state.value.pendingSubscriberCount)
  }

  @Test
  fun registryRejectsAStreamThatClosedBeforeRegistration() = runBlocking {
    val stream = newStream()
    assertTrue(stream.close(DocumentStreamClosePolicy.IMMEDIATE))

    val registry = DocumentStreamRegistry()
    var rejected = false
    try {
      registry.register(stream)
    } catch (_: IllegalStateException) {
      rejected = true
    }

    assertTrue(rejected)
    assertEquals(0, registry.size())
    assertEquals(null, registry.get(documentId))
  }

  @Test
  fun registryRemovesStreamAfterClose() = runBlocking {
    val stream = newStream()
    val registry = DocumentStreamRegistry()
    registry.register(stream)

    assertTrue(registry.close(documentId, DocumentStreamClosePolicy.IMMEDIATE))
    assertEquals(0, registry.size())
    assertEquals(null, registry.get(documentId))
  }

  private fun newStream() = DocumentChangeStream(
    documentId = documentId,
    streamGeneration = StreamGeneration.Initial,
    initialRevision = DocumentRevision.Initial,
    initialSequence = DocumentSequence.Initial,
    config = DocumentStreamConfig(closeTimeoutMillis = 1_000L),
  )

  private fun register(
    stream: DocumentChangeStream,
    id: String,
  ) = stream.registerConsumer(
    DocumentConsumerId(id),
    DocumentConsumerCursor(
      documentId = documentId,
      streamGeneration = StreamGeneration.Initial,
      revision = DocumentRevision.Initial,
      sequence = DocumentSequence.Initial,
      lastTransactionId = null,
    ),
  )
}
