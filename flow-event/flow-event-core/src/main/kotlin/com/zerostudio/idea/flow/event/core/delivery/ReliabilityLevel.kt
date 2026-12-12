package com.zerostudio.idea.flow.event.core.delivery

/**
 * Describes the recovery guarantee a consumer may rely on from a delivery implementation.
 *
 * A level is a contract declaration, not a capability magically supplied by Flow. In particular,
 * [DURABLE], [ACKNOWLEDGED], and [REPLAYABLE] require an implementation with persistence,
 * acknowledgement state, and replay storage respectively. In-memory core streams do not provide
 * those guarantees merely by being configured with one of these values.
 */
public enum class ReliabilityLevel {
  /** Best-effort notification with no recovery or replay guarantee. */
  EPHEMERAL,

  /** Latest authoritative value can be re-read; intermediate state changes may be conflated. */
  STATE,

  /** Events are ordered within a documented stream key or partition. */
  ORDERED,

  /** Accepted events survive process termination through durable storage. */
  DURABLE,

  /** Consumer processing is confirmed through an explicit acknowledgement protocol. */
  ACKNOWLEDGED,

  /** Previously accepted events can be retrieved again through a defined replay cursor. */
  REPLAYABLE,
}
