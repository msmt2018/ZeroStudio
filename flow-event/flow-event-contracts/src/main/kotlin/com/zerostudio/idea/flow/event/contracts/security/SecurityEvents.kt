package com.zerostudio.idea.flow.event.contracts.security

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.AccountId
import com.zerostudio.idea.flow.event.contracts.common.ActionId
import com.zerostudio.idea.flow.event.contracts.common.WarningCode
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.NotificationId
import com.zerostudio.idea.flow.event.contracts.common.PermissionId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId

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
  public val warningCode: WarningCode,
  /** Opaque resource reference associated with the warning; sensitive resource data is not embedded.
   */
  public val resourceId: ResourceId? = null,
) : SecurityEvent {
  init {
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
  public val actionId: ActionId? = null,
) : SecurityEvent {
  init {
    require(transition == NotificationTransition.ACTION_INVOKED == (actionId != null)) {
      "actionId is required only when a notification action is invoked"
    }
  }
}

/** Trust decision for an opaque resource identity. */
public data class TrustStateChanged(
  public val resourceId: ResourceId,
  public val trusted: Boolean,
  public val revision: com.zerostudio.idea.flow.event.core.model.EventVersion,
) : SecurityEvent

/** Certificate metadata only; certificate material and private keys are never embedded. */
public data class CertificateChanged(
  public val resourceId: ResourceId,
  public val revision: com.zerostudio.idea.flow.event.core.model.EventVersion,
  public val expiresAtEpochMillis: Long,
) : SecurityEvent {
  init { require(expiresAtEpochMillis >= 0L) { "expiresAtEpochMillis must be non-negative" } }
}
