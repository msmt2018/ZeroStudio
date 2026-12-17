package com.zerostudio.idea.flow.event.contracts.terminal

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.SessionId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Terminal lifecycle facts and output references; raw command text and output are not payloads. */
public sealed interface TerminalEvent : Event

/**
 * Stable typed topic definitions for the Terminal / PTY contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object TerminalTopics {
  public val events: EventTopic<TerminalEvent> =
    EventTopic.of<TerminalEvent>("zerostudio.terminal.events", schemaVersion = ContractSchemaVersions.TERMINAL)
}

/**
 * Reported transition labels in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class TerminalTransition { CREATED, CLOSED, FOCUSED, RESIZED }
/**
 * Reported transition labels in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class SessionTransition { STARTED, ATTACHED, DETACHED, EXITED }

/**
 * Terminal-domain TerminalLifecycleChanged metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class TerminalLifecycleChanged(
  public val terminalId: ResourceId,
  public val transition: TerminalTransition,
) : TerminalEvent

/**
 * Terminal-domain TerminalSessionChanged metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class TerminalSessionChanged(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  public val transition: SessionTransition,
  /** Process exit status; present only after the session reaches EXITED. */
  public val exitCode: Int? = null,
) : TerminalEvent {
  init {
    require(transition == SessionTransition.EXITED || exitCode == null) {
      "exitCode is only permitted when a session exits"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class CommandStatus { SUBMITTED, STARTED, COMPLETED, FAILED, CANCELLED }

/**
 * Terminal-domain CommandLifecycleChanged metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class CommandLifecycleChanged(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  /** Identity of the submitted command operation, stable across its lifecycle events.
   */
  public val operationId: OperationId,
  public val status: CommandStatus,
  public val exitCode: Int? = null,
  public val failureCode: FailureCode? = null,
) : TerminalEvent {
  init {
    require(status == CommandStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed commands"
    }
    require(
      status == CommandStatus.COMPLETED ||
        status == CommandStatus.FAILED ||
        exitCode == null,
    ) {
      "exitCode is only permitted for completed or failed commands"
    }
    require(status != CommandStatus.COMPLETED || exitCode != null) {
      "exitCode is required for completed commands"
    }
  }
}

/**
 * Finite classification values used by domain event payloads in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class OutputChannel { STDOUT, STDERR }

/** Points to a bounded output chunk owned by the terminal stream, not to the raw chunk itself. */
/**
 * Announces availability of a bounded output resource owned by the terminal stream. The event
 * carries only a resource reference and chunk metadata; consumers retrieve bytes from the
 * terminal stream owner. It is not a transport for stdout/stderr content.
 */
public data class TerminalOutputAvailable(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  public val channel: OutputChannel,
  /** Opaque reference to a bounded output chunk; stdout/stderr bytes are not embedded.
   */
  public val chunk: ResourceId,
  /** Monotonic output-chunk sequence within this terminal session and channel. */
  public val sequence: Long,
  /** Exact byte length of the referenced bounded chunk, not the chunk contents. */
  public val byteCount: Int,
  /** True when the producer truncated the referenced output chunk to its configured bound.
   */
  public val truncated: Boolean = false,
) : TerminalEvent {
  init {
    require(sequence >= 0L) { "sequence must be non-negative" }
    require(byteCount >= 0) { "byteCount must be non-negative" }
  }
}

/**
 * Terminal-domain PtyFailure metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class PtyFailure(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  public val failureCode: FailureCode,
) : TerminalEvent

/**
 * Reported transition labels in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class PtyTransition { CREATED, STARTED, RESIZED, EXITED, ERROR, CLOSED }

/**
 * Terminal-domain PtyLifecycleChanged metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class PtyLifecycleChanged(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  public val ptyId: ResourceId,
  public val transition: PtyTransition,
  public val failureCode: FailureCode? = null,
) : TerminalEvent {
  init {
    require(transition == PtyTransition.ERROR == (failureCode != null)) {
      "A failure code is required only for PTY errors"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Terminal / PTY domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DeviceBridgeStatus { CONNECTED, DISCONNECTED, COMMAND_STARTED, COMMAND_COMPLETED, COMMAND_FAILED }

/**
 * Terminal-domain DeviceBridgeChanged metadata. The terminal/session/PTY owner publishes this
 * notification from its authoritative lifecycle; raw command text and output bytes remain
 * outside Contracts. Runtime adapters assign the routing scope.
 */
public data class DeviceBridgeChanged(
  /** Identity of the terminal session that owns this event.
   */
  public val sessionId: SessionId,
  public val deviceId: ResourceId,
  public val status: DeviceBridgeStatus,
  /** Identity of the submitted command operation, stable across its lifecycle events.
   */
  public val operationId: OperationId? = null,
  public val failureCode: FailureCode? = null,
) : TerminalEvent {
  init {
    require((status == DeviceBridgeStatus.COMMAND_STARTED ||
      status == DeviceBridgeStatus.COMMAND_COMPLETED ||
      status == DeviceBridgeStatus.COMMAND_FAILED) == (operationId != null)) {
      "operationId is required for device bridge commands"
    }
    require(status == DeviceBridgeStatus.COMMAND_FAILED == (failureCode != null)) {
      "A failure code is required only for failed device bridge commands"
    }
  }
}
