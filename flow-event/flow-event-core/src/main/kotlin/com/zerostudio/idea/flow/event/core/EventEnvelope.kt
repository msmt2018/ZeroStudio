package com.zerostudio.idea.flow.event.core

/**
 * Immutable transport envelope separating event payload from delivery metadata.
 *
 * [sequence] is assigned by the publisher/partition that owns ordering; it is
 * not globally ordered unless that publisher explicitly guarantees it.
 * [publishedAtEpochMillis] is observational metadata, not a correctness clock.
 */
data class EventEnvelope<T : Event>(
    val topic: EventTopic<T>,
    val event: T,
    val eventId: String,
    val publishedAtEpochMillis: Long,
    val sequence: Long? = null,
    val correlationId: String? = null,
    val sourceId: String? = null,
) {
    init {
        require(eventId.isNotBlank()) { "eventId must not be blank" }
        require(publishedAtEpochMillis >= 0L) { "publishedAtEpochMillis must be non-negative" }
        require(sequence == null || sequence >= 0L) { "sequence must be non-negative when present" }
        require(correlationId == null || correlationId.isNotBlank()) {
            "correlationId must be null or non-blank"
        }
        require(sourceId == null || sourceId.isNotBlank()) {
            "sourceId must be null or non-blank"
        }
        require(topic.eventType.isInstance(event)) {
            "Payload type ${event::class.qualifiedName} does not match topic ${topic.eventType.qualifiedName}"
        }
    }
}
