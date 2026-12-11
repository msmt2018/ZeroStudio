package com.zerostudio.idea.actions.core.execution

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Selects the dispatcher used for action evaluation and execution.
 *
 * Main is reserved for short non-blocking host operations. CPU and IO work must use their
 * corresponding injected dispatchers. Serial additionally establishes an ordering lane.
 */
sealed interface ActionExecutionPolicy {
  data object Inherit : ActionExecutionPolicy
  data object Main : ActionExecutionPolicy
  data object Cpu : ActionExecutionPolicy
  data object Io : ActionExecutionPolicy

  data class Serial(
    val key: String,
    val lane: Lane = Lane.Cpu,
  ) : ActionExecutionPolicy {
    init { require(key.isNotBlank()) { "Serial execution key cannot be blank" } }
    enum class Lane { INHERIT, MAIN, CPU, IO }
  }
}

/** All dispatchers are injected; the core never creates or owns global dispatcher threads. */
data class ActionExecutionDispatchers(
  val main: CoroutineDispatcher,
  val cpu: CoroutineDispatcher = Dispatchers.Default,
  val io: CoroutineDispatcher = Dispatchers.IO,
  val inherit: CoroutineDispatcher = Dispatchers.Default,
) {
  internal fun resolve(policy: ActionExecutionPolicy): CoroutineDispatcher =
    when (policy) {
      ActionExecutionPolicy.Inherit -> inherit
      ActionExecutionPolicy.Main -> main
      ActionExecutionPolicy.Cpu -> cpu
      ActionExecutionPolicy.Io -> io
      is ActionExecutionPolicy.Serial -> when (policy.lane) {
        ActionExecutionPolicy.Serial.Lane.INHERIT -> inherit
        ActionExecutionPolicy.Serial.Lane.MAIN -> main
        ActionExecutionPolicy.Serial.Lane.CPU -> cpu
        ActionExecutionPolicy.Serial.Lane.IO -> io
      }
    }
}

/** Controls duplicate invocations of the same action in the same context and owner. */
enum class ActionConcurrencyPolicy {
  /** Every invocation receives an independent task. */
  PARALLEL,
  /** Reject a new invocation while one is active. */
  DROP,
  /** Return the existing task while one is active. */
  JOIN,
  /** Cancel active invocations before starting the new invocation. */
  REPLACE,
  /** Queue invocations in FIFO mutex acquisition order. */
  QUEUE,
}
