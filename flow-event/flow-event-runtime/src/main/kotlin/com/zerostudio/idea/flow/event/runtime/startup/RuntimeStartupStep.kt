package com.zerostudio.idea.flow.event.runtime.startup

import com.zerostudio.idea.flow.event.runtime.internal.requireRuntimeIdentifier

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
    requireRuntimeIdentifier(id, "Startup step id")
  }
}
