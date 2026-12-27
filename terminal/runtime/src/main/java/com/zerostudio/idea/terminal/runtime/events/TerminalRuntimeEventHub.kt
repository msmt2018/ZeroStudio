package com.zerostudio.idea.terminal.runtime.events

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import java.io.Closeable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion

/**
 * Low-frequency, immutable lifecycle facts for one terminal session.
 *
 * PTY bytes and command output chunks deliberately do not implement this contract. They are
 * high-frequency ordered streams and remain on their dedicated sequence-aware transport.
 */
sealed interface TerminalRuntimeDomainEvent : Event {
    val sessionId: String

    data class StateChanged(
        override val sessionId: String,
        val revision: Long,
        val phase: TerminalSessionPhase,
        val processId: Int?,
        val processGroupId: Int?,
    ) : TerminalRuntimeDomainEvent

    data class OutputGapDetected(
        override val sessionId: String,
        val firstAvailableSequence: Long,
    ) : TerminalRuntimeDomainEvent

    data class Exited(
        override val sessionId: String,
        val exitCode: Int,
    ) : TerminalRuntimeDomainEvent
}

/**
 * Terminal-domain adapter over ZeroStudio's shared Flow Event Core.
 *
 * Each session owns one exact ScopeId partition. All active collectors for that session receive
 * the same broadcast with shared-buffer backpressure; other sessions are isolated. The bus is
 * owned by this adapter and never closes a caller-owned CoroutineScope.
 *
 * Flow Event Core intentionally has no replay. Callers that need an initial state must read the
 * authoritative session StateFlow/snapshot before collecting lifecycle changes.
 */
class TerminalRuntimeEventHub(
    bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
) : Closeable {
    private val bus = InMemoryEventBus(bufferPolicy)

    fun observe(sessionId: String): Flow<EventEnvelope<TerminalRuntimeDomainEvent>> {
        val scopeId = scopeId(sessionId)
        return bus.events(TOPIC, scopeId).onCompletion {
            // A release requested while collectors are active is retried by the final collector.
            bus.releaseScope(scopeId)
        }
    }

    suspend fun publish(
        sessionId: String,
        event: TerminalRuntimeDomainEvent,
    ): DeliveryResult = bus.publish(TOPIC, validateSessionEvent(sessionId, event), metadata(sessionId))

    fun tryPublish(
        sessionId: String,
        event: TerminalRuntimeDomainEvent,
    ): DeliveryResult = bus.tryPublish(TOPIC, validateSessionEvent(sessionId, event), metadata(sessionId))

    private fun validateSessionEvent(
        sessionId: String,
        event: TerminalRuntimeDomainEvent,
    ): TerminalRuntimeDomainEvent {
        require(event.sessionId == sessionId) {
            "Event sessionId does not match the target session scope"
        }
        scopeId(sessionId)
        return event
    }

    private fun metadata(sessionId: String) = EventMetadata(
        source = SOURCE,
        scopeId = scopeId(sessionId),
        schemaVersion = TOPIC.schemaVersion,
    )

    /**
     * Releases the session's retained sequence metadata after all session publishers and
     * subscriptions have stopped. Returns false while that scope is still active.
     */
    fun release(sessionId: String): Boolean = bus.releaseScope(scopeId(sessionId))

    override fun close() {
        bus.close()
    }

    private fun scopeId(sessionId: String): ScopeId {
        require(sessionId.isNotBlank() && sessionId.length <= MAX_SESSION_ID_LENGTH)
        require(sessionId.none(Char::isISOControl))
        return ScopeId("$SESSION_SCOPE_PREFIX$sessionId")
    }

    private companion object {
        const val SOURCE = "terminal-runtime"
        const val SESSION_SCOPE_PREFIX = "terminal-session:"
        const val MAX_SESSION_ID_LENGTH = 200

        val TOPIC = EventTopic.of(
            id = "terminal.runtime.session.lifecycle",
            eventClass = TerminalRuntimeDomainEvent::class.java,
            schemaVersion = 1,
        )
    }
}
