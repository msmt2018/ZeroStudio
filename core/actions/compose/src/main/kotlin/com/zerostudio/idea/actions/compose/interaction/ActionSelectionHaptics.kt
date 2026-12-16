package com.zerostudio.idea.actions.compose.interaction

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback

/**
 * Emits semantic selection feedback only after a host-published selection actually changes.
 *
 * The initial snapshot is deliberately silent. Identity changes reset the observation baseline,
 * and repeated values never emit. This keeps haptics out of pointer-frame processing and prevents
 * a renderer from treating a click request as an accepted state transition.
 *
 * [toggle] maps changes to ToggleOn/ToggleOff. Non-toggle selection surfaces use SegmentTick.
 */
@Composable
fun rememberActionSelectionHaptics(
    identity: Any,
    selected: Boolean,
    toggle: Boolean = true,
) {
    val feedback = LocalActionHapticFeedback.current
    var previousSelected by remember(identity) { mutableStateOf(selected) }

    LaunchedEffect(identity, selected, toggle, feedback) {
        if (previousSelected != selected) {
            feedback?.perform(
                when {
                    !toggle -> ActionHapticEvent.SELECTION_TICK
                    selected -> ActionHapticEvent.TOGGLE_ON
                    else -> ActionHapticEvent.TOGGLE_OFF
                },
            )
            previousSelected = selected
        }
    }
}
