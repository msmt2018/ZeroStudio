package com.zerostudio.idea.flow.event.runtime.request

import com.zerostudio.idea.flow.event.contracts.common.FailureCode

/** Terminal result delivered to the request owner. */
public sealed interface RequestResult<out T> {
  public data class Completed<T>(public val response: T) : RequestResult<T>

  public data class Failed(public val failureCode: FailureCode) : RequestResult<Nothing>

  public data object TimedOut : RequestResult<Nothing>

  public data object Cancelled : RequestResult<Nothing>
}
