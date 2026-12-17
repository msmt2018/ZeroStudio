package com.zerostudio.idea.actions.compose.interaction

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.zerostudio.idea.actions.core.result.ActionResult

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
 * User-adjustable policy. Keyboard activation is opt-in; semantic selection, toggle, gesture and
 * outcome categories are enabled by default. System/device capability remains authoritative.
 *
 * [frequentTickMinIntervalMillis] prevents dense slider/segmented controls from vibrating on every
 * pointer update. Set it to zero only when the caller already performs its own rate limiting.
 */
data class ActionHapticPolicy(
    val enabled: Boolean = true,
    val keyboardActivation: Boolean = false,
    val selection: Boolean = true,
    val toggles: Boolean = true,
    val gestures: Boolean = true,
    val outcomes: Boolean = true,
    val frequentTickMinIntervalMillis: Long = 40L,
) {
    init {
        require(frequentTickMinIntervalMillis >= 0L) {
            "frequentTickMinIntervalMillis must not be negative"
        }
    }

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

/** Host-level default policy; feature scopes can override it with [ActionHapticProvider]. */
val LocalActionHapticPolicy = staticCompositionLocalOf { ActionHapticPolicy.Default }

/** Null outside ActionTheme; consumers treat the absence of a theme as a silent no-op. */
val LocalActionHapticFeedback = staticCompositionLocalOf<ActionHapticFeedback?> { null }

/** Apply one user/host policy to all nested Action renderers. */
@Composable
fun ActionHapticProvider(
    policy: ActionHapticPolicy,
    content: @Composable () -> Unit,
) {
    val feedback = rememberActionHapticFeedback(policy)
    CompositionLocalProvider(
        LocalActionHapticPolicy provides policy,
        LocalActionHapticFeedback provides feedback,
        content = content,
    )
}

/** Compose adapter over the platform-provided haptic implementation. */
class ActionHapticFeedback internal constructor(
    private val platform: HapticFeedback,
    private val policy: ActionHapticPolicy,
) {
    private var lastFrequentTickUptimeMillis: Long = Long.MIN_VALUE

    /** Map a terminal ActionResult once, from the host's authoritative result observer. */
    fun performResult(result: ActionResult) {
        when (result) {
            is ActionResult.Success -> perform(ActionHapticEvent.CONFIRMED_ACTION)
            is ActionResult.Failure -> perform(ActionHapticEvent.REJECTED_ACTION)
            is ActionResult.PartialSuccess -> perform(
                if (result.failed == 0) ActionHapticEvent.CONFIRMED_ACTION
                else ActionHapticEvent.REJECTED_ACTION,
            )
            is ActionResult.Cancelled,
            is ActionResult.Navigate,
            is ActionResult.ConfirmationRequired,
            is ActionResult.InputRequired,
            is ActionResult.Message,
            is ActionResult.Deferred -> Unit
        }
    }

    fun perform(event: ActionHapticEvent) {
        if (!policy.allows(event)) return
        if (event == ActionHapticEvent.FREQUENT_SELECTION_TICK) {
            val now = SystemClock.uptimeMillis()
            val previous = lastFrequentTickUptimeMillis
            if (previous != Long.MIN_VALUE &&
                now - previous < policy.frequentTickMinIntervalMillis
            ) {
                return
            }
            lastFrequentTickUptimeMillis = now
        }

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

/** Remember the adapter for the current platform feedback instance and effective policy. */
@Composable
fun rememberActionHapticFeedback(
    policy: ActionHapticPolicy? = null,
): ActionHapticFeedback {
    val platform = LocalHapticFeedback.current
    val effectivePolicy = policy ?: LocalActionHapticPolicy.current
    return remember(platform, effectivePolicy) {
        ActionHapticFeedback(platform = platform, policy = effectivePolicy)
    }
}
