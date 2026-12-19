package com.zerostudio.idea.flow.event.contracts.debugger

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.BreakpointId
import com.zerostudio.idea.flow.event.contracts.common.ByteQuantity
import com.zerostudio.idea.flow.event.contracts.common.MetricId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.SequenceRange
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.SessionId

/**
 * Finite classification values used by domain event payloads in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DebuggerState { STARTED, STOPPED, PAUSED, RESUMED, CRASHED }

/**
 * DebuggerStateChanged is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class DebuggerStateChanged(
  public val sessionId: SessionId,
  public val state: DebuggerState,
  public val failureCode: FailureCode? = null,
) : DebuggerEvent {
  init {
    require(state == DebuggerState.CRASHED == (failureCode != null)) {
      "A failure code is required only for crashed debuggers"
    }
  }
}

/**
 * Reported transition labels in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class BreakpointTransition { ADDED, REMOVED, HIT, CHANGED }

/**
 * BreakpointChanged is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class BreakpointChanged(
  public val sessionId: SessionId,
  public val breakpointId: BreakpointId,
  public val transition: BreakpointTransition,
) : DebuggerEvent

/**
 * Reported lifecycle or progress states in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class InspectionStatus { STARTED, PROGRESS, COMPLETED, FAILED }

/**
 * InspectionLifecycleChanged is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class InspectionLifecycleChanged(
  public val sessionId: SessionId,
  /** Stable identity of the inspection operation.
   */
  public val operationId: OperationId,
  public val status: InspectionStatus,
  public val progress: ProgressSnapshot? = null,
  /** Count of inspection findings only; finding text and source ranges are not embedded.
   */
  public val findingCount: Int? = null,
  public val failureCode: FailureCode? = null,
) : DebuggerEvent {
  init {
    require(status == InspectionStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for inspection progress"
    }
    require(status == InspectionStatus.COMPLETED == (findingCount != null)) {
      "findingCount is required only for completed inspections"
    }
    require(findingCount == null || findingCount >= 0) { "findingCount must be non-negative" }
    require(status == InspectionStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed inspections"
    }
  }
}

/**
 * Category labels for the corresponding domain operation or resource in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ProfileSampleKind { CPU, MEMORY, NETWORK, FRAME }

/**
 * ProfileSampleBatchAvailable is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class ProfileSampleBatchAvailable(
  public val sessionId: SessionId,
  public val kind: ProfileSampleKind,
  /** Opaque reference to a bounded profiler sample batch; sample payloads remain external.
   */
  public val batch: ResourceId,
  /** Inclusive sample sequence interval scoped to this session and profile kind. */
  public val sequenceRange: SequenceRange,
) : DebuggerEvent

/**
 * Reported lifecycle or progress states in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class RuntimeProcessStatus { STARTED, EXITED, CRASHED, EXCEPTION, ANR }

/**
 * RuntimeProcessChanged is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class RuntimeProcessChanged(
  public val sessionId: SessionId,
  public val processId: ResourceId,
  public val status: RuntimeProcessStatus,
  public val failureCode: FailureCode? = null,
) : DebuggerEvent {
  init {
    require((status == RuntimeProcessStatus.CRASHED ||
      status == RuntimeProcessStatus.EXCEPTION ||
      status == RuntimeProcessStatus.ANR) == (failureCode != null)) {
      "A failure code is required for crash, exception, or ANR events"
    }
  }
}

/**
 * PerformanceThresholdExceeded is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class PerformanceThresholdExceeded(
  public val sessionId: SessionId,
  /** Stable metric identifier, not a user-facing metric label.
   */
  public val metricId: MetricId,
  public val threshold: Long,
  public val observed: Long,
) : DebuggerEvent {
  init {
    require(threshold >= 0L && observed >= 0L) { "metric values must be non-negative" }
    require(observed > threshold) { "observed must exceed threshold" }
  }
}

/**
 * Finite classification values used by domain event payloads in the Debugger / Profiler domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class MemoryPressure { NORMAL, LOW, CRITICAL }

/**
 * MemoryPressureChanged is a Debugger-domain contract describing an authoritative cross-module fact.
 * The owning Debugger producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. debugger state, breakpoint, inspection, profiler batch reference, process and pressure signals; high-volume samples remain in bounded batch resources.
 */
public data class MemoryPressureChanged(
  public val sessionId: SessionId,
  public val pressure: MemoryPressure,
  /** Optional memory quantity observed by the pressure monitor, expressed in bytes.
   */
  public val observedBytes: ByteQuantity? = null,
) : DebuggerEvent {
  init {
  }
}

/** Stack depth summary for a debugger stop; raw frame names and source text are excluded. */
public data class StackFrameChanged(
  public val sessionId: SessionId,
  public val revision: com.zerostudio.idea.flow.event.core.model.EventVersion,
  public val depth: Int,
) : DebuggerEvent {
  init { require(depth >= 0) { "depth must be non-negative" } }
}
