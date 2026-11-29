package com.zerostudio.idea.core.presentation.components.haptic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.zerostudio.idea.core.common.LocalSettings
import com.zerostudio.idea.settings.data.SettingsKeys

@Composable
fun withHaptic(
    type: HapticFeedbackType = HapticFeedbackType.ContextClick,
    block: () -> Unit
): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val isHapticEnabled = LocalSettings.current[SettingsKeys.HapticsAndVibration]
    val latestBlock = rememberUpdatedState(block)

    return retain(type, haptic, isHapticEnabled) {
        {
            if (isHapticEnabled) haptic.performHapticFeedback(type)
            latestBlock.value()
        }
    }
}