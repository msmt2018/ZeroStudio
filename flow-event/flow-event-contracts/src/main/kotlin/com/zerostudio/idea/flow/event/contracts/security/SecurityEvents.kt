package com.zerostudio.idea.flow.event.contracts.security

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.AccountId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.NotificationId
import com.zerostudio.idea.flow.event.contracts.common.PermissionId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Security facts contain safe identifiers and reason codes only, never secrets or raw PII. */
public sealed interface SecurityEvent : Event

/**
 * Stable typed topic definitions for the Security / Notification contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object SecurityTopics {
  public val events: EventTopic<SecurityEvent> =
    EventTopic.of<SecurityEvent>("zerostudio.security.events", schemaVersion = ContractSchemaVersions.SECURITY)
}

/**
 * Finite classification values used by domain event payloads in the Security / Notification domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class PermissionDecision { REQUESTED, GRANTED, DENIED, REVOKED }

/**
 * PermissionChanged is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class PermissionChanged(
  public val permissionId: PermissionId,
  public val decision: PermissionDecision,
  public val requestId: RequestId,
) : SecurityEvent

/**
 * Terminal outcomes reported by the owning operation in the Security / Notification domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class AuthenticationOutcome { REQUIRED, SUCCEEDED, FAILED, EXPIRED }

/**
 * AuthenticationChanged is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class AuthenticationChanged(
  public val accountId: AccountId,
  public val outcome: AuthenticationOutcome,
  public val failureCode: FailureCode? = null,
) : SecurityEvent {
  init {
    require(outcome == AuthenticationOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed authentication"
    }
  }
}

/**
 * SecurityWarningRaised is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class SecurityWarningRaised(
  /** Stable machine-readable warning code; human-readable warning text is not embedded.
   */
  public val warningCode: String,
  /** Opaque resource reference associated with the warning; sensitive resource data is not embedded.
   */
  public val resourceId: ResourceId? = null,
) : SecurityEvent {
  init {
    requireStableId(warningCode, "warningCode")
  }
}

/**
 * AccountSessionChanged is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class AccountSessionChanged(
  public val accountId: AccountId,
  public val sessionActive: Boolean,
) : SecurityEvent

/**
 * Reported transition labels in the Security / Notification domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class NotificationTransition { CREATED, UPDATED, DISMISSED, ACTION_INVOKED }

/**
 * NotificationChanged is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class NotificationChanged(
  public val notificationId: NotificationId,
  public val transition: NotificationTransition,
  /** Stable notification action identifier; action labels and executable callbacks are not embedded.
   */
  public val actionId: String? = null,
) : SecurityEvent {
  init {
    require(transition == NotificationTransition.ACTION_INVOKED == (actionId != null)) {
      "actionId is required only when a notification action is invoked"
    }
    actionId?.let { requireStableId(it, "actionId") }
  }
}
