/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioExtendedColors
import com.zerostudio.idea.common.compose.theme.ZeroStudioExtendedTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemeSettings

/**
 * Deterministic appearance policy shared by every ComposeBaseActivity.
 *
 * Dynamic color is available only on Android 12 (API 31) and newer. AMOLED mode is
 * effective only when the resolved appearance is dark; settings remain unchanged when
 * the current appearance is light so the preference takes effect again in dark mode.
 */
data class ComposeActivityThemePolicy(
  val darkTheme: Boolean,
  val dynamicColor: Boolean,
  val amoledDark: Boolean,
)

data class ComposeThemeContrastPair(
  val role: String,
  val foreground: Color,
  val background: Color,
  val ratio: Double,
  val passesAa: Boolean,
)

data class ComposeThemeContrastReport(
  val minimumRatio: Double,
  val pairs: List<ComposeThemeContrastPair>,
) {
  val failures: List<ComposeThemeContrastPair>
    get() = pairs.filterNot(ComposeThemeContrastPair::passesAa)

  val passesAa: Boolean
    get() = pairs.isNotEmpty() && failures.isEmpty()
}

val LocalComposeThemeContrastReport = staticCompositionLocalOf<ComposeThemeContrastReport> {
  ComposeThemeContrastReport(minimumRatio = 4.5, pairs = emptyList())
}

/**
 * WCAG 2.2 SC 1.4.3 text contrast audit for Material 3 and ZeroStudio terminal text roles.
 *
 * The foreground is alpha-composited over its actual role background before luminance
 * is evaluated. Decorative outlines and non-text component boundaries are intentionally
 * excluded because they use a different WCAG non-text contrast criterion.
 */
object WcagAaContrastAuditor {
  const val MINIMUM_NORMAL_TEXT_RATIO: Double = 4.5

  fun contrastRatio(foreground: Color, background: Color): Double {
    val opaqueBackground = if (background.alpha < 1f) {
      background.compositeOver(Color.Black)
    } else {
      background
    }
    val opaqueForeground = if (foreground.alpha < 1f) {
      foreground.compositeOver(opaqueBackground)
    } else {
      foreground
    }
    val first = opaqueForeground.luminance().toDouble()
    val second = opaqueBackground.luminance().toDouble()
    val lighter = maxOf(first, second)
    val darker = minOf(first, second)
    return (lighter + 0.05) / (darker + 0.05)
  }

  fun audit(
    colorScheme: ColorScheme,
    extendedColors: ZeroStudioExtendedColors? = null,
  ): ComposeThemeContrastReport {
    val rolePairs = mutableListOf(
      "primary/onPrimary" to (colorScheme.onPrimary to colorScheme.primary),
      "primaryContainer/onPrimaryContainer" to
        (colorScheme.onPrimaryContainer to colorScheme.primaryContainer),
      "secondary/onSecondary" to (colorScheme.onSecondary to colorScheme.secondary),
      "secondaryContainer/onSecondaryContainer" to
        (colorScheme.onSecondaryContainer to colorScheme.secondaryContainer),
      "tertiary/onTertiary" to (colorScheme.onTertiary to colorScheme.tertiary),
      "tertiaryContainer/onTertiaryContainer" to
        (colorScheme.onTertiaryContainer to colorScheme.tertiaryContainer),
      "error/onError" to (colorScheme.onError to colorScheme.error),
      "errorContainer/onErrorContainer" to
        (colorScheme.onErrorContainer to colorScheme.errorContainer),
      "background/onBackground" to (colorScheme.onBackground to colorScheme.background),
      "surface/onSurface" to (colorScheme.onSurface to colorScheme.surface),
      "surface/onSurfaceVariant" to (colorScheme.onSurfaceVariant to colorScheme.surface),
      "surfaceContainerLow/onSurface" to
        (colorScheme.onSurface to colorScheme.surfaceContainerLow),
      "surfaceContainerHigh/onSurface" to
        (colorScheme.onSurface to colorScheme.surfaceContainerHigh),
      "inverseSurface/inverseOnSurface" to
        (colorScheme.inverseOnSurface to colorScheme.inverseSurface),
    )
    if (extendedColors != null) {
      rolePairs += "terminalSurface/terminalText" to
        (extendedColors.terminalText to extendedColors.terminalSurface)
      rolePairs += "terminalAccent/terminalOnAccent" to
        (extendedColors.terminalOnAccent to extendedColors.terminalAccent)
    }

    val pairs = rolePairs.map { (role, colors) ->
      val ratio = contrastRatio(colors.first, colors.second)
      ComposeThemeContrastPair(
        role = role,
        foreground = colors.first,
        background = colors.second,
        ratio = ratio,
        passesAa = ratio >= MINIMUM_NORMAL_TEXT_RATIO,
      )
    }
    return ComposeThemeContrastReport(
      minimumRatio = MINIMUM_NORMAL_TEXT_RATIO,
      pairs = pairs,
    )
  }
}

/**
 * Single Compose entry point for theme policy, Material 3 theme application and contrast
 * diagnostics. The existing ZeroStudioTheme remains the sole palette/typography source.
 */
object ComposeActivityThemeController {

  fun resolvePolicy(
    settings: ZeroStudioThemeSettings,
    systemDark: Boolean,
    sdkInt: Int,
  ): ComposeActivityThemePolicy {
    val dark = when (settings.colorMode) {
      ZeroStudioColorMode.SYSTEM -> systemDark
      ZeroStudioColorMode.LIGHT -> false
      ZeroStudioColorMode.DARK -> true
    }
    return ComposeActivityThemePolicy(
      darkTheme = dark,
      dynamicColor = settings.dynamicColor && sdkInt >= Build.VERSION_CODES.S,
      amoledDark = dark && settings.amoledDark,
    )
  }

  @Composable
  fun Provide(
    settings: ZeroStudioThemeSettings,
    onDarkThemeChanged: (Boolean) -> Unit,
    content: @Composable () -> Unit,
  ) {
    val systemDark = isSystemInDarkTheme()
    val sdkInt = Build.VERSION.SDK_INT
    val policy = remember(
      settings.colorMode,
      settings.dynamicColor,
      settings.amoledDark,
      systemDark,
      sdkInt,
    ) {
      resolvePolicy(settings, systemDark, sdkInt)
    }

    SideEffect {
      onDarkThemeChanged(policy.darkTheme)
    }

    ZeroStudioTheme(
      colorMode = settings.colorMode,
      preset = settings.preset,
      monet = settings.monet,
      dynamicColor = policy.dynamicColor,
      amoledDark = policy.amoledDark,
      seedColor = settings.customSeedColor,
    ) {
      val colorScheme = MaterialTheme.colorScheme
      val extendedColors = ZeroStudioExtendedTheme.colors
      val contrastReport = remember(colorScheme, extendedColors) {
        WcagAaContrastAuditor.audit(colorScheme, extendedColors)
      }
      CompositionLocalProvider(
        LocalComposeThemeContrastReport provides contrastReport,
        content = content,
      )
    }
  }
}
