package com.zerostudio.idea.actions.compose.haptics

import android.os.SystemClock
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback

/**
 * Host-scoped adapter for semantic Action haptics.
 *
 * It delegates to Compose's platform implementation, so unsupported hardware and platform-level
 * haptic preferences retain their native behavior. Frequent slider ticks are rate-limited using a
 * monotonic clock; ordinary events are never throttled or synthesized.
 */
class ActionHapticFeedback internal constructor(
    private val platform: HapticFeedback,
    private val settings: ActionHapticSettings,
) {
    private var lastFrequentTickAtMillis = Long.MIN_VALUE

    @Synchronized
    fun perform(type: ActionHapticType) {
        if (!ActionHapticPolicy.shouldPerform(settings, type)) return

        if (type == ActionHapticType.SEGMENT_FREQUENT_TICK) {
            val now = SystemClock.uptimeMillis()
            val interval = settings.frequentTickIntervalMillis
            if (
                lastFrequentTickAtMillis != Long.MIN_VALUE &&
                now - lastFrequentTickAtMillis < interval
            ) {
                return
            }
            lastFrequentTickAtMillis = now
        }

        platform.performHapticFeedback(ActionHapticDefaults.toPlatformType(type))
    }
}

/** Null outside ActionTheme; components must treat the absence of a host as a silent no-op. */
val LocalActionHapticFeedback = staticCompositionLocalOf<ActionHapticFeedback?> { null }
