package com.zerostudio.idea.actions.compose.haptics

import java.util.Collections

/**
 * User/host preferences for Action-originated haptics.
 *
 * Platform haptic settings and device capability remain authoritative; this object only controls
 * feedback initiated by the ZeroStudio Action renderer. The event set is defensively copied so a
 * caller cannot mutate an active policy after it has been provided to ActionTheme.
 */
class ActionHapticSettings(
    val enabled: Boolean = true,
    disabledTypes: Set<ActionHapticType> = emptySet(),
    val frequentTickIntervalMillis: Long = 50L,
) {
    val disabledTypes: Set<ActionHapticType> =
        Collections.unmodifiableSet(LinkedHashSet(disabledTypes))

    init {
        require(frequentTickIntervalMillis >= 0L) {
            "frequentTickIntervalMillis cannot be negative"
        }
    }

    fun allows(type: ActionHapticType): Boolean =
        enabled && type !in disabledTypes

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is ActionHapticSettings &&
                enabled == other.enabled &&
                disabledTypes == other.disabledTypes &&
                frequentTickIntervalMillis == other.frequentTickIntervalMillis
            )

    override fun hashCode(): Int {
        var result = enabled.hashCode()
        result = 31 * result + disabledTypes.hashCode()
        result = 31 * result + frequentTickIntervalMillis.hashCode()
        return result
    }

    override fun toString(): String =
        "ActionHapticSettings(enabled=$enabled, disabledTypes=$disabledTypes, " +
            "frequentTickIntervalMillis=$frequentTickIntervalMillis)"
}
