package com.zerostudio.idea.flow.event.editor.stream

public enum class DocumentStreamClosePolicy {
  /** Stop new publishes, emit a close marker, and wait boundedly for subscribers to detach. */
  DRAIN,
  /** Stop new publishes and attempt a non-suspending close marker; owner cancels remaining jobs. */
  IMMEDIATE,
}
