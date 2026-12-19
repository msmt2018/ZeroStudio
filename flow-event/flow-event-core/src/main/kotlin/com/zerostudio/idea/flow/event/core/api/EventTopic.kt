package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.requireIdentifier

/**
 * Stable, typed event identity.
 *
 * A topic ID is a schema identity: it must not be reused for a different payload class or
 * incompatible payload schema. Schema evolution is explicit through [schemaVersion].
 */
public class EventTopic<T : Event>(
  public val id: String,
  public val eventClass: Class<T>,
  public val schemaVersion: Int = 1,
) {
  init {
    requireIdentifier(id, "Topic id")
    require(schemaVersion > 0) { "schemaVersion must be positive" }
  }

  override fun equals(other: Any?): Boolean =
    other is EventTopic<*> &&
      id == other.id &&
      eventClass == other.eventClass &&
      schemaVersion == other.schemaVersion

  override fun hashCode(): Int =
    31 * (31 * id.hashCode() + eventClass.hashCode()) + schemaVersion

  override fun toString(): String =
    "EventTopic(id=$id, eventClass=${eventClass.name}, schemaVersion=$schemaVersion)"

  public companion object {
    /** Java-friendly factory that avoids value-class construction and reflection. */
    @JvmStatic
    @JvmOverloads
    public fun <T : Event> of(
      id: String,
      eventClass: Class<T>,
      schemaVersion: Int = 1,
    ): EventTopic<T> = EventTopic(id, eventClass, schemaVersion)

    /** Kotlin reified factory for strongly typed call sites. */
    public inline fun <reified T : Event> of(
      id: String,
      schemaVersion: Int = 1,
    ): EventTopic<T> = EventTopic(id, T::class.java, schemaVersion)
  }
}
