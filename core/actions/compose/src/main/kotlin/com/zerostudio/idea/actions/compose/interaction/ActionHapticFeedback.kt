package com.zerostudio.idea.actions.compose.interaction

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * Semantic haptic events for Action surfaces.
 *
 * Call this at the UI/host boundary that owns the event. Do not emit outcome events from both
 * the component click callback and the asynchronous ActionResult observer.
 */
enum class ActionHapticEvent {
    KEYBOARD_ACTIVATION,
    CONFIRMED_ACTION,
    REJECTED_ACTION,
    TOGGLE_ON,
    TOGGLE_OFF,
    LONG_PRESS,
    CONTEXT_MENU,
    GESTURE_THRESHOLD,
    GESTURE_END,
    SELECTION_TICK,
    FREQUENT_SELECTION_TICK,
}

/**
 * User-adjustable policy. Ordinary button presses are opt-in; semantic state changes and operation
 * outcomes are enabled by default. System/device capability remains authoritative.
 */
data class ActionHapticPolicy(
    val enabled: Boolean = true,
    val keyboardActivation: Boolean = false,
    val selection: Boolean = true,
    val toggles: Boolean = true,
    val gestures: Boolean = true,
    val outcomes: Boolean = true,
) {
    internal fun allows(event: ActionHapticEvent): Boolean {
        if (!enabled) return false
        return when (event) {
            ActionHapticEvent.KEYBOARD_ACTIVATION -> keyboardActivation
            ActionHapticEvent.SELECTION_TICK,
            ActionHapticEvent.FREQUENT_SELECTION_TICK -> selection
            ActionHapticEvent.TOGGLE_ON,
            ActionHapticEvent.TOGGLE_OFF -> toggles
            ActionHapticEvent.LONG_PRESS,
            ActionHapticEvent.CONTEXT_MENU,
            ActionHapticEvent.GESTURE_THRESHOLD,
            ActionHapticEvent.GESTURE_END -> gestures
            ActionHapticEvent.CONFIRMED_ACTION,
            ActionHapticEvent.REJECTED_ACTION -> outcomes
        }
    }

    companion object {
        val Default = ActionHapticPolicy()
        val Disabled = ActionHapticPolicy(enabled = false)
    }
}

/** Compose adapter over the platform-provided haptic implementation. */
class ActionHapticFeedback internal constructor(
    private val platform: HapticFeedback,
    private val policy: ActionHapticPolicy,
) {
    fun perform(event: ActionHapticEvent) {
        if (!policy.allows(event)) return
        val type = when (event) {
            ActionHapticEvent.KEYBOARD_ACTIVATION -> HapticFeedbackType.KeyboardTap
            ActionHapticEvent.CONFIRMED_ACTION -> HapticFeedbackType.Confirm
            ActionHapticEvent.REJECTED_ACTION -> HapticFeedbackType.Reject
            ActionHapticEvent.TOGGLE_ON -> HapticFeedbackType.ToggleOn
            ActionHapticEvent.TOGGLE_OFF -> HapticFeedbackType.ToggleOff
            ActionHapticEvent.LONG_PRESS -> HapticFeedbackType.LongPress
            ActionHapticEvent.CONTEXT_MENU -> HapticFeedbackType.ContextClick
            ActionHapticEvent.GESTURE_THRESHOLD -> HapticFeedbackType.GestureThresholdActivate
            ActionHapticEvent.GESTURE_END -> HapticFeedbackType.GestureEnd
            ActionHapticEvent.SELECTION_TICK -> HapticFeedbackType.SegmentTick
            ActionHapticEvent.FREQUENT_SELECTION_TICK -> HapticFeedbackType.SegmentFrequentTick
        }
        platform.performHapticFeedback(type)
    }
}

/** Remember the adapter for the current platform feedback instance and policy. */
@Composable
fun rememberActionHapticFeedback(
    policy: ActionHapticPolicy = ActionHapticPolicy.Default,
): ActionHapticFeedback {
    val platform = LocalHapticFeedback.current
    return remember(platform, policy) {
        ActionHapticFeedback(platform = platform, policy = policy)
    }
}
