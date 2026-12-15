package com.zerostudio.idea.flow.event.runtime.startup

/**
 * One ordered startup action and the compensation returned after it succeeds.
 *
 * The [start] action must either complete atomically or clean up its own partial acquisition
 * before throwing. The returned compensation is registered only after [start] returns.
 */
public class RuntimeStartupStep(
  public val id: String,
  public val start: suspend () -> RuntimeStartupCompensation,
) {
  init {
    require(id.isNotBlank()) { "Startup step id must not be blank" }
  }
}
