package com.zerostudio.idea.flow.event.core

import kotlin.reflect.KClass

/**
 * A stable, strongly typed routing key for events.
 *
 * The [name] is an application-defined identifier and must remain stable across
 * refactors when it is used for diagnostics, persisted metadata, or adapters.
 * Equality includes both the identifier and runtime payload class, preventing
 * accidental routing across topics that reuse a name with different types.
 */
class EventTopic<T : Event> private constructor(
    val name: String,
    val eventType: KClass<T>,
) {
    init {
        require(name.isNotBlank()) { "Event topic name must not be blank" }
        require(name == name.trim()) { "Event topic name must not contain surrounding whitespace" }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is EventTopic<*> && name == other.name && eventType == other.eventType)

    override fun hashCode(): Int = 31 * name.hashCode() + eventType.hashCode()

    override fun toString(): String = "EventTopic(name=$name, eventType=${eventType.qualifiedName})"

    companion object {
        /**
         * Creates a topic with an explicit stable name and payload class.
         * Use one canonical topic instance per event contract where practical.
         */
        fun <T : Event> create(name: String, eventType: KClass<T>): EventTopic<T> =
            EventTopic(name, eventType)
    }
}

/** Type-safe Kotlin factory that avoids repeating the event class token. */
inline fun <reified T : Event> eventTopic(name: String): EventTopic<T> =
    EventTopic.create(name, T::class)
