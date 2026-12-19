package com.zerostudio.idea.ui.compose.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalZeroStudioAmoled = staticCompositionLocalOf { false }

private val ZeroLightScheme = lightColorScheme(
    primary = ZeroStudioColor.LightPrimary,
    onPrimary = ZeroStudioColor.LightOnPrimary,
    primaryContainer = ZeroStudioColor.LightPrimaryContainer,
    onPrimaryContainer = ZeroStudioColor.LightOnPrimaryContainer,
    secondary = ZeroStudioColor.LightSecondary,
    onSecondary = ZeroStudioColor.LightOnSecondary,
    secondaryContainer = ZeroStudioColor.LightSecondaryContainer,
    onSecondaryContainer = ZeroStudioColor.LightOnSecondaryContainer,
    tertiary = ZeroStudioColor.LightTertiary,
    onTertiary = ZeroStudioColor.LightOnTertiary,
    tertiaryContainer = ZeroStudioColor.LightTertiaryContainer,
    onTertiaryContainer = ZeroStudioColor.LightOnTertiaryContainer,
    error = ZeroStudioColor.LightError,
    onError = ZeroStudioColor.LightOnError,
    errorContainer = ZeroStudioColor.LightErrorContainer,
    onErrorContainer = ZeroStudioColor.LightOnErrorContainer,
    background = ZeroStudioColor.LightBackground,
    onBackground = ZeroStudioColor.LightOnBackground,
    surface = ZeroStudioColor.LightSurface,
    onSurface = ZeroStudioColor.LightOnSurface,
    surfaceVariant = ZeroStudioColor.LightSurfaceVariant,
    onSurfaceVariant = ZeroStudioColor.LightOnSurfaceVariant,
    outline = ZeroStudioColor.LightOutline,
    outlineVariant = ZeroStudioColor.LightOutlineVariant,
    inverseSurface = ZeroStudioColor.LightInverseSurface,
    inverseOnSurface = ZeroStudioColor.LightInverseOnSurface,
    inversePrimary = ZeroStudioColor.LightInversePrimary,
    surfaceDim = ZeroStudioColor.LightSurfaceDim,
    surfaceBright = ZeroStudioColor.LightSurfaceBright,
    surfaceContainerLowest = ZeroStudioColor.LightSurfaceContainerLowest,
    surfaceContainerLow = ZeroStudioColor.LightSurfaceContainerLow,
    surfaceContainer = ZeroStudioColor.LightSurfaceContainer,
    surfaceContainerHigh = ZeroStudioColor.LightSurfaceContainerHigh,
    surfaceContainerHighest = ZeroStudioColor.LightSurfaceContainerHighest,
)

private val ZeroDarkScheme = darkColorScheme(
    primary = ZeroStudioColor.DarkPrimary,
    onPrimary = ZeroStudioColor.DarkOnPrimary,
    primaryContainer = ZeroStudioColor.DarkPrimaryContainer,
    onPrimaryContainer = ZeroStudioColor.DarkOnPrimaryContainer,
    secondary = ZeroStudioColor.DarkSecondary,
    onSecondary = ZeroStudioColor.DarkOnSecondary,
    secondaryContainer = ZeroStudioColor.DarkSecondaryContainer,
    onSecondaryContainer = ZeroStudioColor.DarkOnSecondaryContainer,
    tertiary = ZeroStudioColor.DarkTertiary,
    onTertiary = ZeroStudioColor.DarkOnTertiary,
    tertiaryContainer = ZeroStudioColor.DarkTertiaryContainer,
    onTertiaryContainer = ZeroStudioColor.DarkOnTertiaryContainer,
    error = ZeroStudioColor.DarkError,
    onError = ZeroStudioColor.DarkOnError,
    errorContainer = ZeroStudioColor.DarkErrorContainer,
    onErrorContainer = ZeroStudioColor.DarkOnErrorContainer,
    background = ZeroStudioColor.DarkBackground,
    onBackground = ZeroStudioColor.DarkOnBackground,
    surface = ZeroStudioColor.DarkSurface,
    onSurface = ZeroStudioColor.DarkOnSurface,
    surfaceVariant = ZeroStudioColor.DarkSurfaceVariant,
    onSurfaceVariant = ZeroStudioColor.DarkOnSurfaceVariant,
    outline = ZeroStudioColor.DarkOutline,
    outlineVariant = ZeroStudioColor.DarkOutlineVariant,
    inverseSurface = ZeroStudioColor.DarkInverseSurface,
    inverseOnSurface = ZeroStudioColor.DarkInverseOnSurface,
    inversePrimary = ZeroStudioColor.DarkInversePrimary,
    surfaceDim = ZeroStudioColor.DarkSurfaceDim,
    surfaceBright = ZeroStudioColor.DarkSurfaceBright,
    surfaceContainerLowest = ZeroStudioColor.DarkSurfaceContainerLowest,
    surfaceContainerLow = ZeroStudioColor.DarkSurfaceContainerLow,
    surfaceContainer = ZeroStudioColor.DarkSurfaceContainer,
    surfaceContainerHigh = ZeroStudioColor.DarkSurfaceContainerHigh,
    surfaceContainerHighest = ZeroStudioColor.DarkSurfaceContainerHighest,
)

private val ZeroTypography = Typography(
    displayLarge = androidx.compose.material3.Typography().displayLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold),
    headlineLarge = androidx.compose.material3.Typography().headlineLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold),
    headlineMedium = androidx.compose.material3.Typography().headlineMedium.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold),
    titleLarge = androidx.compose.material3.Typography().titleLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold),
    titleMedium = androidx.compose.material3.Typography().titleMedium.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium),
    bodyLarge = androidx.compose.material3.Typography().bodyLarge.copy(fontFamily = FontFamily.SansSerif, lineHeight = 28.sp),
    bodyMedium = androidx.compose.material3.Typography().bodyMedium.copy(fontFamily = FontFamily.SansSerif, lineHeight = 24.sp),
    labelLarge = androidx.compose.material3.Typography().labelLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium),
)

@Composable
fun ZeroStudioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = if (darkTheme) {
        if (amoledBlack) ZeroDarkScheme.copy(
            background = ZeroStudioColor.AmoledBlack,
            surface = ZeroStudioColor.AmoledBlack,
            surfaceDim = ZeroStudioColor.AmoledBlack,
            surfaceContainerLowest = ZeroStudioColor.AmoledBlack,
            surfaceContainerLow = Color(0xFF080808),
            surfaceContainer = Color(0xFF101010),
        ) else ZeroDarkScheme
    } else ZeroLightScheme

    CompositionLocalProvider(LocalZeroStudioAmoled provides (darkTheme && amoledBlack)) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ZeroTypography,
            shapes = Shapes(),
            content = content,
        )
    }
}
