package com.zerostudio.idea.flow.event.contracts.ai

import com.zerostudio.idea.flow.event.contracts.common.AgentId
import com.zerostudio.idea.flow.event.contracts.common.ConversationId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ToolCallId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.CorrelationId

/** AI lifecycle metadata only; prompts, completions, tokens and private context are excluded. */
public sealed interface AssistantEvent : Event

public object AssistantTopics {
  public val events: EventTopic<AssistantEvent> =
    EventTopic.of<AssistantEvent>("zerostudio.assistant.events")
}

public enum class ConversationTransition { CREATED, CLOSED, SELECTED }

public data class ConversationChanged(
  public val conversationId: ConversationId,
  public val transition: ConversationTransition,
) : AssistantEvent

public enum class MessageTransition { SUBMITTED, RECEIVED, UPDATED, FAILED }

public data class MessageLifecycleChanged(
  public val conversationId: ConversationId,
  public val messageId: String,
  public val transition: MessageTransition,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require(messageId.isNotBlank()) { "messageId must not be blank" }
    require((transition == MessageTransition.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed messages"
    }
  }
}

public enum class ToolCallStatus { STARTED, COMPLETED, FAILED, CANCELLED, APPROVAL_REQUESTED }

public data class ToolCallChanged(
  public val conversationId: ConversationId,
  public val agentId: AgentId,
  public val toolCallId: ToolCallId,
  public val status: ToolCallStatus,
  public val correlationId: CorrelationId,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require((status == ToolCallStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed tool calls"
    }
  }
}

public enum class ApprovalDecision { GRANTED, DENIED }

public data class ApprovalDecided(
  public val conversationId: ConversationId,
  public val toolCallId: ToolCallId,
  public val decision: ApprovalDecision,
  public val correlationId: CorrelationId,
) : AssistantEvent

public data class ModelStreamProgress(
  public val conversationId: ConversationId,
  public val requestId: RequestId,
  public val receivedTokenCount: Long,
) : AssistantEvent {
  init {
    require(receivedTokenCount >= 0L) { "receivedTokenCount must be non-negative" }
  }
}

public enum class AgentStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

public data class AgentLifecycleChanged(
  public val conversationId: ConversationId,
  public val agentId: AgentId,
  public val requestId: RequestId,
  public val status: AgentStatus,
  public val receivedTokenCount: Long = 0L,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require(receivedTokenCount >= 0L) { "receivedTokenCount must be non-negative" }
    require((status == AgentStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed agent runs"
    }
  }
}

public enum class StreamOutcome { COMPLETED, FAILED, CANCELLED }

public data class ModelStreamFinished(
  public val conversationId: ConversationId,
  public val requestId: RequestId,
  public val outcome: StreamOutcome,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require((outcome == StreamOutcome.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed model streams"
    }
  }
}
