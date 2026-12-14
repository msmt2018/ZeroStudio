package com.zerostudio.idea.flow.event.contracts.lsp

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ServerId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** LSP coordination facts correlate requests to document revisions without carrying source text. */
public sealed interface LanguageServerEvent : Event

public object LanguageServerTopics {
  public val events: EventTopic<LanguageServerEvent> =
    EventTopic.of<LanguageServerEvent>("zerostudio.language-server.events")
}

public enum class ServerTransition { STARTED, STOPPED, CRASHED, RESTARTED, INITIALIZED }

public data class LanguageServerStateChanged(
  public val serverId: ServerId,
  public val transition: ServerTransition,
  public val failureCode: FailureCode? = null,
) : LanguageServerEvent {
  init {
    require((transition == ServerTransition.CRASHED) == (failureCode != null)) {
      "A failure code is required only for crashed servers"
    }
  }
}

public enum class LanguageRequestOutcome { COMPLETED, FAILED, CANCELLED }
public enum class LanguageFeature {
  COMPLETION, HOVER, DEFINITION, REFERENCES, RENAME, CODE_ACTION, FORMATTING, SEMANTIC_TOKENS,
}

public data class LanguageRequestFinished(
  public val serverId: ServerId,
  public val requestId: RequestId,
  public val feature: LanguageFeature,
  public val documentId: DocumentId,
  public val documentRevision: ContractRevision,
  public val outcome: LanguageRequestOutcome,
  public val failureCode: FailureCode? = null,
) : LanguageServerEvent {
  init {
    require((outcome == LanguageRequestOutcome.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed language requests"
    }
  }
}

public data class DiagnosticsRevisionPublished(
  public val serverId: ServerId,
  public val documentId: DocumentId,
  public val documentRevision: ContractRevision,
  public val diagnosticCount: Int,
) : LanguageServerEvent {
  init {
    require(diagnosticCount >= 0) { "diagnosticCount must be non-negative" }
  }
}

public data class LanguageServerCapabilitiesChanged(
  public val serverId: ServerId,
  public val capabilitiesRevision: ContractRevision,
) : LanguageServerEvent
