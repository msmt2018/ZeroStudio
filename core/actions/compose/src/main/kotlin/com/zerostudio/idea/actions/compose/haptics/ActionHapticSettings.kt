package com.zerostudio.idea.actions.compose.haptics

/**
 * User/host preferences for Action-originated haptics.
 *
 * Platform haptic settings and device capability remain authoritative; this object only controls
 * feedback initiated by the ZeroStudio Action renderer.
 */
data class ActionHapticSettings(
    val enabled: Boolean = true,
    val disabledTypes: Set<ActionHapticType> = emptySet(),
    val frequentTickIntervalMillis: Long = 50L,
) {
    init {
        require(frequentTickIntervalMillis >= 0L) {
            "frequentTickIntervalMillis cannot be negative"
        }
    }

    fun allows(type: ActionHapticType): Boolean =
        enabled && type !in disabledTypes
}
