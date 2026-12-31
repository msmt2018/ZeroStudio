/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ZeroStudioColorMode { SYSTEM, LIGHT, DARK }

enum class ZeroStudioPresetTheme(val label: String, val seed: Color) {
  SAKURA("樱花粉", Color(0xFFF2B8C6)),
  BAY("海湾蓝", Color(0xFF4378A2)),
  MEADOW("原野绿", Color(0xFF627F55)),
  AUTUMN("秋黄", Color(0xFFE6A938)),
  CORAL("丹霞橙", Color(0xFFE86A42)),
  VIOLET("暮光紫", Color(0xFF7C4DFF)),
  TEAL("青瓷碧", Color(0xFF2A8C82)),
  CRIMSON("莓果红", Color(0xFFB83B5E)),
  INDIGO("靛青蓝", Color(0xFF3B4CCA)),
  ICE("冰川青", Color(0xFF56CFE1)),
  NEUTRAL("中性黑", Color(0xFF2B2B2B)),
  MINIMAL("极简灰", Color(0xFFF5F6F7)),
  POLAR("极地蓝", Color(0xFF4C5E6B)),
  AMBER("琥珀棕", Color(0xFF9C6644)),
  GOLD("鎏金", Color(0xFFC9A227)),
  CLAUDE("Claude", Color(0xFF6750A4))
}

enum class ZeroStudioMonetTheme(
  val label: String,
  val primary: Color,
  val secondary: Color,
  val tertiary: Color
) {
  LILY("睡莲晨雾", Color(0xFF6E8FA3), Color(0xFFA8C3B8), Color(0xFFD7B4C4)),
  SUNRISE("日出印象", Color(0xFFD97B48), Color(0xFF6A8196), Color(0xFFE5B88B)),
  HAYSTACK("干草堆", Color(0xFFC88D55), Color(0xFF7C6A87), Color(0xFFE8C597)),
  GIVERNY("吉维尼", Color(0xFF5D8A66), Color(0xFFC97B93), Color(0xFFD6CFA8)),
  ROUEN("鲁昂教堂", Color(0xFF8C7AA8), Color(0xFFC4A484), Color(0xFF5B6B82)),
  VENICE("威尼斯", Color(0xFFB85A6C), Color(0xFF5C7FA3), Color(0xFFE3B26F)),
  ROSE("莫奈玫瑰", Color(0xFFB85A76), Color(0xFF8B6F92), Color(0xFFE8B9C7)),
  PEACH("莫奈蜜桃", Color(0xFFD97B48), Color(0xFFAA765F), Color(0xFFE9B78E)),
  AMBER("莫奈琥珀", Color(0xFF9B6B32), Color(0xFF826C4A), Color(0xFFE0B35A)),
  LIME("莫奈青柠", Color(0xFF6D8B45), Color(0xFF7D8061), Color(0xFFC6D58A)),
  SAGE("莫奈鼠尾草", Color(0xFF66846B), Color(0xFF7B8F7C), Color(0xFFB7C9A8)),
  TEAL("莫奈青碧", Color(0xFF2A8C82), Color(0xFF5B8987), Color(0xFF9DC9C3)),
  SKY("莫奈天蓝", Color(0xFF4B83A8), Color(0xFF6F8FA5), Color(0xFFB8D7E8)),
  INDIGO("莫奈靛青", Color(0xFF4B5C9C), Color(0xFF68779E), Color(0xFFAEB8D8)),
  PLUM("莫奈梅紫", Color(0xFF76517F), Color(0xFF90718E), Color(0xFFD0B3D5)),
  FUCHSIA("莫奈紫红", Color(0xFF9A4D83), Color(0xFF8B648D), Color(0xFFD7A8C9))
}

@Immutable
data class ZeroStudioExtendedColors(
  val terminalSurface: Color,
  val terminalText: Color,
  val terminalAccent: Color,
  val terminalOnAccent: Color,
  val terminalControlSurface: Color,
  val terminalDivider: Color,
  val glassHighlight: Color,
  val progressActive: Color,
  val progressDone: Color,
  val progressIdle: Color
)

/**
 * Resolved dark appearance for components that need non-Material visual adaptation.
 *
 * This value is derived from the same theme mode that produces [MaterialTheme.colorScheme],
 * so feature components must not independently inspect AppCompat or system night-mode state.
 */
val LocalZeroStudioDarkMode = staticCompositionLocalOf { false }

private val LocalZeroStudioExtendedColors = staticCompositionLocalOf {
  ZeroStudioExtendedColors(
    terminalSurface = Color(0xFF0F0D13),
    terminalText = Color(0xFFE6E0E9),
    terminalAccent = Color(0xFFCFBCFF),
    terminalOnAccent = Color(0xFF381E72),
    terminalControlSurface = Color(0xFF2B292F),
    terminalDivider = Color(0xFF494551),
    glassHighlight = Color.White.copy(alpha = 0.62f),
    progressActive = Color(0xFFEAB308),
    progressDone = Color(0x57EAB308),
    progressIdle = Color(0x2E787880)
  )
}

object ZeroStudioThemeTokens {
  val lightPrimary = Color(0xFF4F378A)
  val lightOnPrimary = Color.White
  val lightPrimaryContainer = Color(0xFF6750A4)
  val lightOnPrimaryContainer = Color(0xFFE0D2FF)
  val lightSecondary = Color(0xFF63597C)
  val lightSecondaryContainer = Color(0xFFE1D4FD)
  val lightOnSecondaryContainer = Color(0xFF1F1635)
  val lightSurface = Color(0xFFFDF7FF)
  val lightOnSurface = Color(0xFF1D1B20)
  val lightOnSurfaceVariant = Color(0xFF494551)
  val lightSurfaceContainerLow = Color(0xFFF8F2FA)
  val lightSurfaceContainerLowest = Color.White
  val lightOutlineVariant = Color(0xFFCBC4D2)

  val darkPrimary = Color(0xFFCFBCFF)
  val darkOnPrimary = Color(0xFF381E72)
  val darkPrimaryContainer = Color(0xFF6750A4)
  val darkOnPrimaryContainer = Color(0xFFE0D2FF)
  val darkSecondaryContainer = Color(0xFF4D4465)
  val darkOnSecondaryContainer = Color(0xFFE9DDFF)
  val darkSurface = Color(0xFF141218)
  val darkOnSurface = Color(0xFFE6E0E9)
  val darkOnSurfaceVariant = Color(0xFFCBC4D2)
  val darkSurfaceContainerLowest = Color(0xFF0F0D13)
  val darkSurfaceContainerLow = Color(0xFF1D1B20)
  val darkSurfaceContainer = Color(0xFF211F24)
  val darkSurfaceContainerHigh = Color(0xFF2B292F)
  val darkSurfaceContainerHighest = Color(0xFF36343A)
  val darkOutlineVariant = Color(0xFF494551)

  val swatchSakura = Color(0xFFF2B8C6)
  val swatchBay = Color(0xFF4378A2)
  val swatchMeadow = Color(0xFF627F55)
  val swatchAutumn = Color(0xFFE6A938)
  val swatchCoral = Color(0xFFE86A42)
  val swatchViolet = Color(0xFF7C4DFF)
  val swatchTeal = Color(0xFF2A8C82)
  val swatchCrimson = Color(0xFFB83B5E)
  val swatchIndigo = Color(0xFF3B4CCA)
  val swatchIce = Color(0xFF56CFE1)
  val swatchNeutral = Color(0xFF2B2B2B)
  val swatchMinimal = Color(0xFFF5F6F7)
  val swatchPolar = Color(0xFF4C5E6B)
  val swatchAmber = Color(0xFF9C6644)
  val swatchGold = Color(0xFFC9A227)
}

private val ZeroStudioLightColors = lightColorScheme(
  primary = ZeroStudioThemeTokens.lightPrimary,
  onPrimary = ZeroStudioThemeTokens.lightOnPrimary,
  primaryContainer = ZeroStudioThemeTokens.lightPrimaryContainer,
  onPrimaryContainer = ZeroStudioThemeTokens.lightOnPrimaryContainer,
  secondary = ZeroStudioThemeTokens.lightSecondary,
  onSecondary = Color.White,
  secondaryContainer = ZeroStudioThemeTokens.lightSecondaryContainer,
  onSecondaryContainer = ZeroStudioThemeTokens.lightOnSecondaryContainer,
  tertiary = Color(0xFF765B00),
  onTertiary = Color.White,
  tertiaryContainer = Color(0xFFC9A74D),
  onTertiaryContainer = Color(0xFF241A00),
  error = Color(0xFFBA1A1A),
  onError = Color.White,
  errorContainer = Color(0xFFFFDAD6),
  onErrorContainer = Color(0xFF410002),
  background = ZeroStudioThemeTokens.lightSurface,
  onBackground = ZeroStudioThemeTokens.lightOnSurface,
  surface = ZeroStudioThemeTokens.lightSurface,
  surfaceContainerLowest = ZeroStudioThemeTokens.lightSurfaceContainerLowest,
  surfaceContainerLow = ZeroStudioThemeTokens.lightSurfaceContainerLow,
  surfaceContainer = Color(0xFFF2ECF4),
  surfaceContainerHigh = Color(0xFFECE6EE),
  surfaceContainerHighest = Color(0xFFE6E0E9),
  onSurface = ZeroStudioThemeTokens.lightOnSurface,
  onSurfaceVariant = ZeroStudioThemeTokens.lightOnSurfaceVariant,
  outline = Color(0xFF7A7582),
  outlineVariant = ZeroStudioThemeTokens.lightOutlineVariant,
  inverseSurface = Color(0xFF322F35),
  inverseOnSurface = Color(0xFFF5EFF7),
  inversePrimary = Color(0xFFCFBCFF)
)

private val ZeroStudioDarkColors = darkColorScheme(
  primary = ZeroStudioThemeTokens.darkPrimary,
  onPrimary = ZeroStudioThemeTokens.darkOnPrimary,
  primaryContainer = ZeroStudioThemeTokens.darkPrimaryContainer,
  onPrimaryContainer = ZeroStudioThemeTokens.darkOnPrimaryContainer,
  secondary = Color(0xFFCDC0E9),
  onSecondary = Color(0xFF342B4B),
  secondaryContainer = ZeroStudioThemeTokens.darkSecondaryContainer,
  onSecondaryContainer = ZeroStudioThemeTokens.darkOnSecondaryContainer,
  tertiary = Color(0xFFE7C365),
  onTertiary = Color(0xFF3E2E00),
  tertiaryContainer = Color(0xFFC9A74D),
  onTertiaryContainer = Color(0xFF241A00),
  error = Color(0xFFFFB4AB),
  onError = Color(0xFF690005),
  errorContainer = Color(0xFF93000A),
  onErrorContainer = Color(0xFFFFDAD6),
  background = ZeroStudioThemeTokens.darkSurface,
  onBackground = ZeroStudioThemeTokens.darkOnSurface,
  surface = ZeroStudioThemeTokens.darkSurface,
  surfaceContainerLowest = ZeroStudioThemeTokens.darkSurfaceContainerLowest,
  surfaceContainerLow = ZeroStudioThemeTokens.darkSurfaceContainerLow,
  surfaceContainer = ZeroStudioThemeTokens.darkSurfaceContainer,
  surfaceContainerHigh = ZeroStudioThemeTokens.darkSurfaceContainerHigh,
  surfaceContainerHighest = ZeroStudioThemeTokens.darkSurfaceContainerHighest,
  onSurface = ZeroStudioThemeTokens.darkOnSurface,
  onSurfaceVariant = ZeroStudioThemeTokens.darkOnSurfaceVariant,
  outline = Color(0xFF948E9C),
  outlineVariant = ZeroStudioThemeTokens.darkOutlineVariant,
  inverseSurface = Color(0xFFE6E0E9),
  inverseOnSurface = Color(0xFF322F35),
  inversePrimary = Color(0xFF6750A4)
)

private val ZeroStudioTypography = Typography(
  displayLarge = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 36.sp,
    lineHeight = 44.sp,
    letterSpacing = (-0.25).sp
  ),
  displaySmall = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 28.sp,
    lineHeight = 36.sp
  ),
  headlineMedium = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Medium,
    fontSize = 24.sp,
    lineHeight = 32.sp
  ),
  titleLarge = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Medium,
    fontSize = 20.sp,
    lineHeight = 28.sp
  ),
  titleMedium = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.15.sp
  ),
  bodyMedium = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.25.sp
  ),
  labelLarge = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Medium,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.1.sp
  ),
  labelSmall = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.4.sp
  )
)

private val ZeroStudioShapes = Shapes(
  extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
  small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
  medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
  large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
  extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)
)

@Composable
fun ZeroStudioTheme(
  colorMode: ZeroStudioColorMode = ZeroStudioColorMode.SYSTEM,
  preset: ZeroStudioPresetTheme = ZeroStudioPresetTheme.CLAUDE,
  monet: ZeroStudioMonetTheme? = null,
  dynamicColor: Boolean = false,
  amoledDark: Boolean = false,
  seedColor: Color? = null,
  content: @Composable () -> Unit
) {
  val context = LocalContext.current
  val systemDark = isSystemInDarkTheme()
  val dark = when (colorMode) {
    ZeroStudioColorMode.SYSTEM -> systemDark
    ZeroStudioColorMode.LIGHT -> false
    ZeroStudioColorMode.DARK -> true
  }

  val seed = seedColor ?: monet?.primary ?: preset.seed
  val base = when {
    dynamicColor && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S ->
      if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    monet != null -> if (dark) {
      darkColorScheme(
        primary = monet.primary,
        secondary = monet.secondary,
        tertiary = monet.tertiary,
        background = ZeroStudioThemeTokens.darkSurface,
        surface = ZeroStudioThemeTokens.darkSurface
      )
    } else {
      lightColorScheme(
        primary = monet.primary,
        secondary = monet.secondary,
        tertiary = monet.tertiary,
        background = ZeroStudioThemeTokens.lightSurface,
        surface = ZeroStudioThemeTokens.lightSurface
      )
    }
    preset != ZeroStudioPresetTheme.CLAUDE -> if (dark) {
      ZeroStudioDarkColors.copy(primary = seed, inversePrimary = preset.seed)
    } else {
      ZeroStudioLightColors.copy(primary = seed, inversePrimary = preset.seed)
    }
    dark -> ZeroStudioDarkColors
    else -> ZeroStudioLightColors
  }

  val colorScheme = if (dark && amoledDark) {
    base.copy(
      background = Color.Black,
      surface = Color.Black,
      surfaceContainerLowest = Color.Black,
      surfaceContainerLow = Color(0xFF08070A),
      surfaceContainer = Color(0xFF0F0D13)
    )
  } else base

  // The onboarding terminal is a fixed dark instrument panel in both app themes.
  // Its background and text must not inherit the light/dark surface palette.
  val extended = ZeroStudioExtendedColors(
    terminalSurface = Color(0xFF0F0D13),
    terminalText = Color(0xFFE6E0E9),
    terminalAccent = Color(0xFFCFBCFF),
    terminalOnAccent = Color(0xFF381E72),
    terminalControlSurface = Color(0xFF2B292F),
    terminalDivider = Color(0xFF494551),
    glassHighlight = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.72f),
    progressActive = Color(0xFFEAB308),
    progressDone = Color(0x57EAB308),
    progressIdle = if (dark) Color.White.copy(alpha = 0.16f) else Color(0x1F787880)
  )

  CompositionLocalProvider(
    LocalZeroStudioExtendedColors provides extended,
    LocalZeroStudioDarkMode provides dark,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = ZeroStudioTypography,
      shapes = ZeroStudioShapes,
      content = content
    )
  }
}

object ZeroStudioExtendedTheme {
  val colors: ZeroStudioExtendedColors
    @Composable get() = LocalZeroStudioExtendedColors.current
}
