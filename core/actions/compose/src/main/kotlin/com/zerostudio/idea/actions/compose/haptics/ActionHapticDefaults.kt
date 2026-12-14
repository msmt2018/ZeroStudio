package com.zerostudio.idea.actions.compose.haptics

import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/** Maps Action semantic events to the platform Compose haptic vocabulary. */
object ActionHapticDefaults {
    fun toPlatformType(type: ActionHapticType): HapticFeedbackType =
        when (type) {
            ActionHapticType.CONFIRM -> HapticFeedbackType.Confirm
            ActionHapticType.REJECT -> HapticFeedbackType.Reject
            ActionHapticType.TOGGLE_ON -> HapticFeedbackType.ToggleOn
            ActionHapticType.TOGGLE_OFF -> HapticFeedbackType.ToggleOff
            ActionHapticType.LONG_PRESS -> HapticFeedbackType.LongPress
            ActionHapticType.CONTEXT_CLICK -> HapticFeedbackType.ContextClick
            ActionHapticType.GESTURE_THRESHOLD_ACTIVATE ->
                HapticFeedbackType.GestureThresholdActivate
            ActionHapticType.GESTURE_END -> HapticFeedbackType.GestureEnd
            ActionHapticType.SEGMENT_TICK -> HapticFeedbackType.SegmentTick
            ActionHapticType.SEGMENT_FREQUENT_TICK ->
                HapticFeedbackType.SegmentFrequentTick
        }
}
