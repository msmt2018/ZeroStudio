package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.SegmentedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material 3 single-choice segmented control for one resolved ActionGroup.
 *
 * The supplied list is already ordered by the canonical ActionTree. It must contain one non-null
 * group identity, unique action/node identities, and exactly one checked visible option. The
 * selected value and all enabled states remain host-published; this component only dispatches the
 * selected Action and never changes local selection state.
 */
@Composable
fun ActionSegmentedControl(
    actions: List<ResolvedActionTreeNode.Action>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    ancestorsEnabled: Boolean = true,
    iconContent: ActionIconContent? = null,
) {
    val visible = actions.filter { it.state.visible }
    require(visible.size >= 2) { "ActionSegmentedControl requires at least two visible options" }
    require(visible.all { !it.state.indeterminate }) {
        "Single-choice segmented options cannot use indeterminate state"
    }
    require(visible.all { it.definition.presentationKind == ActionPresentationKind.SEGMENTED_ITEM }) {
        "Every segmented option must use SEGMENTED_ITEM presentation"
    }
    val groupId = visible.first().definition.groupId
    require(groupId != null && visible.all { it.definition.groupId == groupId }) {
        "All segmented options must belong to the same non-null ActionGroupId"
    }
    require(visible.map { it.definition.id }.distinct().size == visible.size) {
        "Segmented options must have unique ActionIds"
    }
    require(visible.map { it.id }.distinct().size == visible.size) {
        "Segmented options must have unique ActionNodeIds"
    }
    require(visible.count { it.state.checked } == 1) {
        "A single-choice segmented control requires exactly one checked option"
    }

    val selectedActionId = visible.single { it.state.checked }.definition.id
    val haptics = LocalActionHapticFeedback.current
    var previousSelectedActionId by remember(groupId) { mutableStateOf(selectedActionId) }
    LaunchedEffect(groupId, selectedActionId) {
        if (previousSelectedActionId != selectedActionId) {
            haptics?.perform(ActionHapticEvent.SELECTION_TICK)
        }
        previousSelectedActionId = selectedActionId
    }

    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        visible.forEachIndexed { index, node ->
            val definition = node.definition
            val state = node.state
            val enabled = ancestorsEnabled && state.isInteractable
            val disabledReason = state.disabledReason
                ?: if (!ancestorsEnabled) "Parent action group is disabled" else null
            val actionIcon = definition.icon
            SegmentedButton(
                selected = state.checked,
                onClick = { if (!state.checked) onAction(node) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = visible.size),
                modifier = Modifier.semantics {
                    contentDescription = definition.accessibilityLabel ?: definition.title
                    role = Role.RadioButton
                    selected = state.checked
                    disabledReason?.let { stateDescription = it }
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (actionIcon != null && iconContent != null) {
                        iconContent.Content(actionIcon, Modifier.size(18.dp), null)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(definition.title, maxLines = 1)
                }
            }
        }
    }
}
