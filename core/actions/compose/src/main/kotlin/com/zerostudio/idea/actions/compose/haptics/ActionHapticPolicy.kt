package com.zerostudio.idea.actions.compose.haptics

/**
 * Central policy gate for semantic haptic events.
 *
 * Callers must invoke this policy only after a real interaction/state transition has been accepted.
 * The policy intentionally does not infer success from a click or from a composable recomposition.
 */
object ActionHapticPolicy {
    fun shouldPerform(
        settings: ActionHapticSettings,
        type: ActionHapticType,
    ): Boolean = settings.allows(type)
}
