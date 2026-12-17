package com.zerostudio.idea.flow.event.contracts.lsp

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ServerId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** LSP coordination facts correlate requests to document revisions without carrying source text. */
public sealed interface LanguageServerEvent : Event

/**
 * Stable typed topic definitions for the Language Server contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object LanguageServerTopics {
  public val events: EventTopic<LanguageServerEvent> =
    EventTopic.of<LanguageServerEvent>("zerostudio.language-server.events", schemaVersion = ContractSchemaVersions.LANGUAGE_SERVER)
}

/**
 * Reported transition labels in the Language Server domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ServerTransition { STARTED, STOPPED, CRASHED, RESTARTED, INITIALIZED }

/**
 * LanguageServerStateChanged is a Language Server-domain contract describing an authoritative cross-module fact.
 * The owning Language Server producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. server state, request outcome, diagnostics revision and capabilities; source text, diagnostics payloads and protocol messages stay on dedicated APIs.
 */
public data class LanguageServerStateChanged(
  public val serverId: ServerId,
  public val transition: ServerTransition,
  public val failureCode: FailureCode? = null,
) : LanguageServerEvent {
  init {
    require(transition == ServerTransition.CRASHED == (failureCode != null)) {
      "A failure code is required only for crashed servers"
    }
  }
}

/**
 * Terminal outcomes reported by the owning operation in the Language Server domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class LanguageRequestOutcome { COMPLETED, FAILED, CANCELLED }
/**
 * Finite classification values used by domain event payloads in the Language Server domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class LanguageFeature {
  COMPLETION, HOVER, DEFINITION, REFERENCES, RENAME, CODE_ACTION, FORMATTING, SEMANTIC_TOKENS,
}

/**
 * LanguageRequestFinished is a Language Server-domain contract describing an authoritative cross-module fact.
 * The owning Language Server producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. server state, request outcome, diagnostics revision and capabilities; source text, diagnostics payloads and protocol messages stay on dedicated APIs.
 */
public data class LanguageRequestFinished(
  public val serverId: ServerId,
  public val requestId: RequestId,
  public val feature: LanguageFeature,
  public val documentId: DocumentId,
  /** Authoritative document revision against which the diagnostic count was computed.
   */
  public val documentRevision: ContractRevision,
  public val outcome: LanguageRequestOutcome,
  public val failureCode: FailureCode? = null,
) : LanguageServerEvent {
  init {
    require(outcome == LanguageRequestOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed language requests"
    }
  }
}

/**
 * DiagnosticsRevisionPublished is a Language Server-domain contract describing an authoritative cross-module fact.
 * The owning Language Server producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. server state, request outcome, diagnostics revision and capabilities; source text, diagnostics payloads and protocol messages stay on dedicated APIs.
 */
public data class DiagnosticsRevisionPublished(
  public val serverId: ServerId,
  public val documentId: DocumentId,
  /** Authoritative document revision against which the diagnostic count was computed.
   */
  public val documentRevision: ContractRevision,
  /** Count only; diagnostic messages, ranges and source text remain on the diagnostics API. */
  /** Number of diagnostics only; messages, ranges, source text and fixes stay on the diagnostics API.
   */
  public val diagnosticCount: Int,
) : LanguageServerEvent {
  init {
    require(diagnosticCount >= 0) { "diagnosticCount must be non-negative" }
  }
}

/**
 * LanguageServerCapabilitiesChanged is a Language Server-domain contract describing an authoritative cross-module fact.
 * The owning Language Server producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. server state, request outcome, diagnostics revision and capabilities; source text, diagnostics payloads and protocol messages stay on dedicated APIs.
 */
public data class LanguageServerCapabilitiesChanged(
  public val serverId: ServerId,
  /** Revision of the server capability snapshot, not a transport sequence.
   */
  public val capabilitiesRevision: ContractRevision,
) : LanguageServerEvent
