package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import java.util.Collections

enum class ActionTreeDiagnosticNodeType {
  ACTION, GROUP, SUBMENU, DYNAMIC_GROUP, SEPARATOR, HEADER,
}

enum class ActionTreeDiagnosticCode {
  ACTION_NOT_REGISTERED,
  ACTION_EVALUATION_FAILED,
  ACTION_HIDDEN_BY_HANDLER,
  ACTION_DISABLED_BY_HANDLER,
  ACTION_BUSY,
  PARENT_GROUP_HIDDEN,
  PARENT_GROUP_DISABLED,
  GROUP_VISIBILITY_NEVER,
  GROUP_HAS_NO_VISIBLE_CHILDREN,
  GROUP_HAS_NO_ENABLED_CHILDREN,
  GROUP_DISABLED_BY_POLICY,
  SUBMENU_HAS_NO_VISIBLE_CHILDREN,
  DYNAMIC_GROUP_FAILED,
}

/** A reason is explicit diagnostic data, not a user-facing localized string. */
data class ActionTreeDiagnosticReason(
  val code: ActionTreeDiagnosticCode,
  val message: String,
)

/**
 * Debug-oriented trace for one source ActionTree node.
 *
 * Hidden nodes are intentionally retained here even though normal renderers omit them from
 * [ActionTreeSnapshot.nodes]. The trace contains metadata only and never captures handler objects.
 */
data class ActionTreeNodeDiagnostic(
  val nodeId: ActionNodeId,
  val actionId: ActionId? = null,
  val title: String? = null,
  val type: ActionTreeDiagnosticNodeType,
  val parentNodeId: ActionNodeId? = null,
  val depth: Int,
  val visible: Boolean,
  val enabled: Boolean?,
  reasons: Collection<ActionTreeDiagnosticReason> = emptyList(),
) {
  val reasons: List<ActionTreeDiagnosticReason> =
    Collections.unmodifiableList(reasons.toList())

  init {
    require(depth >= 0)
    require(title == null || title.isNotBlank())
    require(this.reasons.none { it.message.isBlank() })
  }
}
