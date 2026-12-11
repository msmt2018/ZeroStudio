package com.zerostudio.idea.flow.event.core.api

/**
 * Stable, typed event identity.
 *
 * A topic ID is a schema identity: it must not be reused for a different payload class or
 * incompatible payload schema. Schema evolution belongs in the event contract and its version.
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

  override fun toString(): String =
    "EventTopic(id=$id, eventClass=${eventClass.name})"

  public companion object {
    public inline fun <reified T : Event> of(id: String): EventTopic<T> =
      EventTopic(id, T::class.java)
  }
}
