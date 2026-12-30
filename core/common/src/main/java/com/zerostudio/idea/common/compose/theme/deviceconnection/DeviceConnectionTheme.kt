package com.zerostudio.idea.common.compose.theme.deviceconnection

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalDeviceConnectionColors = staticCompositionLocalOf<DeviceConnectionColors> {
    error("DeviceConnectionColors not provided. Wrap content with DeviceConnectionTheme.")
}

/**
 * Feature-level semantic colors derived from the active ZeroStudio Material 3 theme.
 *
 * This adapter does not install another MaterialTheme or force dark mode. It maps the shared
 * application ColorScheme to device-connection-specific roles while retaining stable status and
 * connection-channel colors.
 */
@Composable
fun DeviceConnectionTheme(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme) {
        DeviceConnectionDarkColors.copy(
            background = scheme.background,
            surfacePanel = scheme.surfaceContainer,
            surfaceHighlight = scheme.surfaceContainerHigh,
            border = scheme.outlineVariant,
            primary = scheme.primary,
            primaryGradientStart = scheme.primary,
            primaryGradientEnd = scheme.tertiary,
            textPrimary = scheme.onSurface,
            textSecondary = scheme.onSurfaceVariant,
            consoleBackground = scheme.surfaceContainerLowest,
            consoleText = scheme.onSurface,
            consoleCommand = scheme.tertiary,
            consolePath = scheme.primary,
            consoleError = scheme.error,
        )
    }
    CompositionLocalProvider(LocalDeviceConnectionColors provides colors, content = content)
}

val deviceConnectionColors: DeviceConnectionColors
    @Composable
    @ReadOnlyComposable
    get() = LocalDeviceConnectionColors.current
