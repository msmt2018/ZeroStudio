package com.zerostudio.idea.flow.event.contracts.network

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.TransferId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Network facts use opaque service IDs; URLs, headers and credentials are excluded. */
public sealed interface NetworkEvent : Event

public object NetworkTopics {
  public val events: EventTopic<NetworkEvent> =
    EventTopic.of<NetworkEvent>("zerostudio.network.events")
}

public enum class Connectivity { CONNECTED, DISCONNECTED, UNAVAILABLE }

public data class ConnectivityChanged(
  public val connectivity: Connectivity,
  public val networkType: String? = null,
) : NetworkEvent

public enum class HttpMethod { GET, POST, PUT, PATCH, DELETE, OTHER }

public data class HttpRequestStarted(
  public val requestId: RequestId,
  public val serviceId: ResourceId,
  public val method: HttpMethod,
) : NetworkEvent

public enum class RequestOutcome { COMPLETED, FAILED, CANCELLED }

public data class HttpRequestFinished(
  public val requestId: RequestId,
  public val outcome: RequestOutcome,
  public val statusCode: Int? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(statusCode == null || statusCode in 100..599) { "statusCode must be an HTTP status" }
    require(outcome == RequestOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed requests"
    }
  }
}

public enum class TransferDirection { DOWNLOAD, UPLOAD }
public enum class TransferStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

public data class TransferLifecycleChanged(
  public val transferId: TransferId,
  public val direction: TransferDirection,
  public val status: TransferStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(status == TransferStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for transfer progress"
    }
    require(status == TransferStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed transfers"
    }
  }
}

public enum class WebSocketStatus { CONNECTED, DISCONNECTED, MESSAGE_AVAILABLE, FAILED }

public data class WebSocketChanged(
  public val connectionId: ResourceId,
  public val status: WebSocketStatus,
  public val message: ResourceId? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(status == WebSocketStatus.MESSAGE_AVAILABLE == (message != null)) {
      "A message reference is required only when a message becomes available"
    }
    require(status == WebSocketStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed WebSocket connections"
    }
  }
}
