package com.zerostudio.idea.flow.event.contracts.ai

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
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

/**
 * Stable typed topic definitions for the AI Assistant contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object AssistantTopics {
  public val events: EventTopic<AssistantEvent> =
    EventTopic.of<AssistantEvent>("zerostudio.assistant.events", schemaVersion = ContractSchemaVersions.ASSISTANT)
}

/**
 * Reported transition labels in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ConversationTransition { CREATED, CLOSED, SELECTED }

/**
 * AI-assistant ConversationChanged metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class ConversationChanged(
  public val conversationId: ConversationId,
  public val transition: ConversationTransition,
) : AssistantEvent

/**
 * Reported transition labels in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class MessageTransition { SUBMITTED, RECEIVED, UPDATED, FAILED }

/**
 * AI-assistant MessageLifecycleChanged metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class MessageLifecycleChanged(
  public val conversationId: ConversationId,
  /** Stable message identity within the conversation; message content is not embedded.
   */
  public val messageId: String,
  public val transition: MessageTransition,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    requireStableId(messageId, "messageId")
    require(transition == MessageTransition.FAILED == (failureCode != null)) {
      "A failure code is required only for failed messages"
    }
  }
}

/**
 * Reported lifecycle or progress states in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ToolCallStatus { STARTED, COMPLETED, FAILED, CANCELLED, APPROVAL_REQUESTED }

/**
 * AI-assistant ToolCallChanged metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class ToolCallChanged(
  public val conversationId: ConversationId,
  public val agentId: AgentId,
  public val toolCallId: ToolCallId,
  public val status: ToolCallStatus,
  /** Request/tool-call correlation identity; it does not carry tool arguments or results.
   */
  public val correlationId: CorrelationId,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require(status == ToolCallStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed tool calls"
    }
  }
}

/**
 * Finite classification values used by domain event payloads in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ApprovalDecision { GRANTED, DENIED }

/**
 * AI-assistant ApprovalDecided metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class ApprovalDecided(
  public val conversationId: ConversationId,
  public val toolCallId: ToolCallId,
  public val decision: ApprovalDecision,
  /** Request/tool-call correlation identity; it does not carry tool arguments or results.
   */
  public val correlationId: CorrelationId,
) : AssistantEvent

/**
 * AI-assistant ModelStreamProgress metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class ModelStreamProgress(
  public val conversationId: ConversationId,
  public val requestId: RequestId,
  /** Cumulative tokens received for this request, not a per-event token delta.
   */
  public val receivedTokenCount: Long,
) : AssistantEvent {
  init {
    require(receivedTokenCount >= 0L) { "receivedTokenCount must be non-negative" }
  }
}

/**
 * Reported lifecycle or progress states in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class AgentStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * AI-assistant AgentLifecycleChanged metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class AgentLifecycleChanged(
  public val conversationId: ConversationId,
  public val agentId: AgentId,
  public val requestId: RequestId,
  public val status: AgentStatus,
  /** Cumulative tokens received for this request, not a per-event token delta.
   */
  public val receivedTokenCount: Long = 0L,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require(receivedTokenCount >= 0L) { "receivedTokenCount must be non-negative" }
    require(status == AgentStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed agent runs"
    }
  }
}

/**
 * Terminal outcomes reported by the owning operation in the AI Assistant domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class StreamOutcome { COMPLETED, FAILED, CANCELLED }

/**
 * AI-assistant ModelStreamFinished metadata. The conversation, agent, or tool executor that owns the
 * referenced lifecycle publishes this fact; prompts, completions, token content and private
 * context are deliberately excluded. Runtime adapters assign the routing scope.
 */
public data class ModelStreamFinished(
  public val conversationId: ConversationId,
  public val requestId: RequestId,
  public val outcome: StreamOutcome,
  public val failureCode: FailureCode? = null,
) : AssistantEvent {
  init {
    require(outcome == StreamOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed model streams"
    }
  }
}
