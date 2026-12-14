package com.zerostudio.idea.actions.compose.haptics

/**
 * Semantic haptic events emitted by Action presentation and interaction boundaries.
 *
 * These values describe user-visible meaning. They are not business events and must never be
 * emitted from Action handlers, progress callbacks, scroll frames or pointer-move loops.
 */
enum class ActionHapticType {
    CONFIRM,
    REJECT,
    TOGGLE_ON,
    TOGGLE_OFF,
    LONG_PRESS,
    CONTEXT_CLICK,
    GESTURE_THRESHOLD_ACTIVATE,
    GESTURE_END,
    SEGMENT_TICK,
    SEGMENT_FREQUENT_TICK,
}
