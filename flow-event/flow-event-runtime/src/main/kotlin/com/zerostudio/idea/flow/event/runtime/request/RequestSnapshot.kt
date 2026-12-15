package com.zerostudio.idea.flow.event.runtime.request

import com.zerostudio.idea.flow.event.contracts.common.RequestId

/** Immutable request lifecycle view; response payloads are delivered only to the caller. */
public data class RequestSnapshot(
  public val id: RequestId,
  public val state: RequestState,
)
