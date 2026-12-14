package com.zerostudio.idea.actions.compose.interaction

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Resolves host and Android system motion preferences into one renderer policy.
 *
 * A host may request reduced motion, while the system animator setting can additionally disable
 * nonessential transitions. The host cannot force animations on against the system setting.
 */
object ActionMotionPolicy {
    fun resolveReducedMotion(
        hostReducedMotion: Boolean,
        respectSystemMotion: Boolean,
        systemAnimationsEnabled: Boolean,
    ): Boolean = hostReducedMotion || (respectSystemMotion && !systemAnimationsEnabled)
}

/**
 * Observes Android's animator-duration setting while the ActionTheme is composed.
 *
 * ValueAnimator.areAnimatorsEnabled() is the platform source of truth. The content observer keeps
 * the Compose tree synchronized if the user changes the system setting while the app is running.
 */
@Composable
internal fun rememberSystemAnimationsEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var enabled by remember(resolver) {
        mutableStateOf(ValueAnimator.areAnimatorsEnabled())
    }

    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = ValueAnimator.areAnimatorsEnabled()
            }
        }
        val settingUri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        resolver.registerContentObserver(settingUri, false, observer)
        enabled = ValueAnimator.areAnimatorsEnabled()

        onDispose {
            resolver.unregisterContentObserver(observer)
        }
    }

    return enabled
}
