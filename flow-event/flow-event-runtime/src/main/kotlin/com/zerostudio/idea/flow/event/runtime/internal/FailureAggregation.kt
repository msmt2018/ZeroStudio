package com.zerostudio.idea.flow.event.runtime.internal

/**
 * Adds a secondary teardown failure without replacing the first failure.
 *
 * Self-suppression is ignored because Throwable.addSuppressed rejects it.
 */
internal fun mergeFailure(current: Throwable?, next: Throwable): Throwable {
  if (current == null) return next
  if (current !== next) current.addSuppressed(next)
  return current
}
