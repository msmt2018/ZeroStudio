package com.zerostudio.idea.flow.event.contracts.security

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

public object SecurityTopics {
  public val events: EventTopic<SecurityEvent> =
    EventTopic.of<SecurityEvent>("zerostudio.security.events")
}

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
  public val warningCode: String,
  public val resourceId: ResourceId? = null,
) : SecurityEvent {
  init {
    require(warningCode.isNotBlank()) { "warningCode must not be blank" }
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

public enum class NotificationTransition { CREATED, UPDATED, DISMISSED, ACTION_INVOKED }

/**
 * NotificationChanged is a Security-domain contract describing an authoritative cross-module fact.
 * The owning Security producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. permission, authentication, warning, account-session and notification facts; secrets and raw PII are excluded.
 */
public data class NotificationChanged(
  public val notificationId: NotificationId,
  public val transition: NotificationTransition,
  public val actionId: String? = null,
) : SecurityEvent {
  init {
    require(transition == NotificationTransition.ACTION_INVOKED == (actionId != null)) {
      "actionId is required only when a notification action is invoked"
    }
    require(actionId == null || actionId.isNotBlank()) { "actionId must not be blank" }
  }
}
