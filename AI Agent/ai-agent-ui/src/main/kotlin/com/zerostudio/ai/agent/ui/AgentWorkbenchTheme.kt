package com.zerostudio.ai.agent.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object AgentWorkbenchDimensions {
    val hostContextBarHeight = 32.dp
    val panelHeaderHeight = 56.dp
    val compactCorner = 8.dp
    val standardCorner = 12.dp
    val prominentCorner = 16.dp
    val contentPadding = 12.dp
    val itemSpacing = 8.dp
    val minimumTouchTarget = 48.dp
    val zero = 0.dp
    val raisedElevation = 1.dp
    val space2 = 2.dp
    val space4 = 4.dp
    val space6 = 6.dp
    val space8 = 8.dp
    val space14 = 14.dp
    val space16 = 16.dp
}

object AgentWorkbenchPalette {
    val darkCanvas = Color(0xFF18181B)
    val darkRaised = Color(0xFF202024)
    val darkElevated = Color(0xFF27272A)
    val darkInk = Color(0xFFFAFAFA)
    val darkInkSecondary = Color(0xFFA1A1AA)
    val darkBorder = Color(0xFF3F3F46)
    val darkAmber = Color(0xFFD6A24A)
    val darkOnAmber = Color(0xFF18181B)
    val darkSuccess = Color(0xFF65A982)
    val darkError = Color(0xFFE07878)

    val lightCanvas = Color(0xFFF4F4F5)
    val lightRaised = Color(0xFFFFFFFF)
    val lightElevated = Color(0xFFEDEDEF)
    val lightInk = Color(0xFF18181B)
    val lightInkSecondary = Color(0xFF52525B)
    val lightBorder = Color(0xFFD4D4D8)
    val lightAmber = Color(0xFF8A5A12)
    val lightOnAmber = Color(0xFFFFFFFF)
    val lightSuccess = Color(0xFF28734A)
    val lightError = Color(0xFFB42318)
}

private val DarkColors = darkColorScheme(
    primary = AgentWorkbenchPalette.darkAmber,
    onPrimary = AgentWorkbenchPalette.darkOnAmber,
    background = AgentWorkbenchPalette.darkCanvas,
    onBackground = AgentWorkbenchPalette.darkInk,
    surface = AgentWorkbenchPalette.darkRaised,
    onSurface = AgentWorkbenchPalette.darkInk,
    surfaceContainerHigh = AgentWorkbenchPalette.darkElevated,
    onSurfaceVariant = AgentWorkbenchPalette.darkInkSecondary,
    outline = AgentWorkbenchPalette.darkBorder,
    error = AgentWorkbenchPalette.darkError,
    onError = AgentWorkbenchPalette.darkInk,
)

private val LightColors = lightColorScheme(
    primary = AgentWorkbenchPalette.lightAmber,
    onPrimary = AgentWorkbenchPalette.lightOnAmber,
    background = AgentWorkbenchPalette.lightCanvas,
    onBackground = AgentWorkbenchPalette.lightInk,
    surface = AgentWorkbenchPalette.lightRaised,
    onSurface = AgentWorkbenchPalette.lightInk,
    surfaceContainerHigh = AgentWorkbenchPalette.lightElevated,
    onSurfaceVariant = AgentWorkbenchPalette.lightInkSecondary,
    outline = AgentWorkbenchPalette.lightBorder,
    error = AgentWorkbenchPalette.lightError,
    onError = AgentWorkbenchPalette.lightRaised,
)

private val AgentTypography = Typography(
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

/** Material 3 theme used by the embedded Agent panel. */
@Composable
fun AgentWorkbenchTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AgentTypography,
        content = content,
    )
}
