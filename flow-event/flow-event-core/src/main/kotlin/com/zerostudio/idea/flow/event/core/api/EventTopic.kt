package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.EventVersion

/**
 * Typed topic identity. The same topicId must always represent the same event schema/version.
 * Scope filtering is explicit; a topic does not implicitly broadcast across project boundaries.
 */
public class EventTopic<T : Event>(
  public val id: String,
  public val eventClass: Class<T>,
  public val schemaVersion: Int = 1,
) {
  /** Typed schema version view, preserving the existing Int constructor/property API. */
  public val version: EventVersion
    get() = EventVersion(schemaVersion)

  init {
    require(id.isNotBlank()) { "Topic id must not be blank" }
    require(schemaVersion > 0) { "Topic schemaVersion must be positive" }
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
    public inline fun <reified T : Event> of(
      id: String,
      schemaVersion: Int = 1,
    ): EventTopic<T> = EventTopic(id, T::class.java, schemaVersion)
  }
}
