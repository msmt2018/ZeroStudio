package com.zerostudio.idea.actions.core.state

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionRevision

data class ActionStateKey(val actionId: ActionId, val contextId: ActionContextId)
data class ActionState(
  val visible: Boolean = true,
  val enabled: Boolean = true,
  val checked: Boolean = false,
  val indeterminate: Boolean = false,
  val loading: Boolean = false,
  val progress: Float? = null,
  val progressText: String? = null,
  val subtitle: String? = null,
  val badge: String? = null,
  val disabledReason: String? = null,
  val revision: ActionRevision = ActionRevision(0L),
  val visibilityReason: String? = null,
) {
  init {
    require(progress == null || (progress.isFinite() && progress in 0f..1f))
    require(progressText == null || progressText.isNotBlank())
    require(subtitle == null || subtitle.isNotBlank())
    require(badge == null || badge.isNotBlank())
    require(disabledReason == null || disabledReason.isNotBlank())
    require(visibilityReason == null || visibilityReason.isNotBlank())
    require(!checked || !indeterminate)
    require(!enabled || disabledReason == null)
  }
  /** True while an action is pending or publishing determinate/indeterminate progress. */
  val isBusy: Boolean get() = loading || progress != null

  /** A busy action cannot be dispatched again until the host publishes a non-busy snapshot. */
  val isInteractable: Boolean get() = visible && enabled && !isBusy
}
