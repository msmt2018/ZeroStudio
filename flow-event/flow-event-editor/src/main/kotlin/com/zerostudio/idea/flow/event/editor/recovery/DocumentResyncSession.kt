package com.zerostudio.idea.flow.event.editor.recovery

/** Explicit state machine for one correlated snapshot recovery attempt. */
public class DocumentResyncSession(
  public val request: DocumentResyncRequest,
) {
  public var phase: ResyncPhase = ResyncPhase.CREATED
    private set

  public fun transition(next: ResyncPhase) {
    require(next in allowedTransitions.getValue(phase)) {
      "Invalid resync transition: $phase -> $next"
    }
    phase = next
  }

  public companion object {
    private val allowedTransitions: Map<ResyncPhase, Set<ResyncPhase>> =
      mapOf(
        ResyncPhase.CREATED to setOf(ResyncPhase.ACQUIRING, ResyncPhase.CANCELLED, ResyncPhase.FAILED),
        ResyncPhase.ACQUIRING to setOf(ResyncPhase.ACQUIRED, ResyncPhase.CANCELLED, ResyncPhase.FAILED),
        ResyncPhase.ACQUIRED to setOf(ResyncPhase.VALIDATING, ResyncPhase.CANCELLED, ResyncPhase.FAILED),
        ResyncPhase.VALIDATING to setOf(ResyncPhase.INSTALLING, ResyncPhase.CANCELLED, ResyncPhase.FAILED),
        ResyncPhase.INSTALLING to setOf(ResyncPhase.COMPLETED, ResyncPhase.CANCELLED, ResyncPhase.FAILED),
        ResyncPhase.COMPLETED to emptySet(),
        ResyncPhase.CANCELLED to emptySet(),
        ResyncPhase.FAILED to emptySet(),
      )
  }
}

public enum class ResyncPhase {
  CREATED,
  ACQUIRING,
  ACQUIRED,
  VALIDATING,
  INSTALLING,
  COMPLETED,
  CANCELLED,
  FAILED,
}
