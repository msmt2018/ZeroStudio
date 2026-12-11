package com.zerostudio.idea.flow.event.core.api

/**
 * Typed topic identity. The same topicId must always represent the same event schema/version.
 * Scope filtering is explicit; a topic does not implicitly broadcast across project boundaries.
 */
public class EventTopic<T : Event>(
  public val id: String,
  public val eventClass: Class<T>,
) {
  init {
    require(id.isNotBlank()) { "Topic id must not be blank" }
  }

  override fun equals(other: Any?): Boolean =
    other is EventTopic<*> && id == other.id && eventClass == other.eventClass

  override fun hashCode(): Int = 31 * id.hashCode() + eventClass.hashCode()
  override fun toString(): String = "EventTopic(id=$id, eventClass=${eventClass.name})"

  public companion object {
    public inline fun <reified T : Event> of(id: String): EventTopic<T> =
      EventTopic(id, T::class.java)
  }
}
