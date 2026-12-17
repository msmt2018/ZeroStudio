package com.zerostudio.idea.flow.event.runtime.startup

/**
 * Reverses one successfully completed startup step.
 *
 * Implementations must be safe to invoke from a NonCancellable cleanup context. A compensation
 * should release only resources acquired by its corresponding step and must not assume that
 * later startup steps were completed.
 */
public fun interface RuntimeStartupCompensation {
  /** Verifies that the resource acquired by this step is still ready before startup commits. */
  public suspend fun verify() = Unit

  public suspend fun rollback()
}
