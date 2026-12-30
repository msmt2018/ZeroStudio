/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemePreferenceStore
import com.zerostudio.idea.common.ui.adaptive.AdaptiveWindowInfo
import com.zerostudio.idea.common.ui.adaptive.calculateWindowHeightClass
import com.zerostudio.idea.common.ui.adaptive.calculateWindowWidthClass
import kotlinx.coroutines.flow.StateFlow

/** Whether the current Activity window contains a separating fold/hinge. */
val LocalHasSeparatingHinge = staticCompositionLocalOf { false }

/** Complete platform fold/hinge geometry for layouts that need more than a boolean. */
val LocalWindowLayoutInfo = staticCompositionLocalOf<WindowLayoutInfo?> { null }

/** Shared window-size and fold posture snapshot for all ComposeBaseActivity descendants. */
val LocalAdaptiveWindowInfo = staticCompositionLocalOf<AdaptiveWindowInfo> {
  error("LocalAdaptiveWindowInfo is available only inside ComposeBaseActivity content")
}

/** Current app locale selection; null languageTag means follow the system locale. */
val LocalComposeAppLocale = staticCompositionLocalOf<ComposeAppLocale> {
  error("LocalComposeAppLocale is available only inside ComposeBaseActivity content")
}

/**
 * Common Compose root. Theme, locale, insets and window state are observed here once, then
 * provided to descendants. The supplied context is always the Application context.
 */
@Composable
internal fun ComposeActivityRoot(
  applicationContext: Context,
  windowLayoutInfo: StateFlow<WindowLayoutInfo?>,
  onSystemBarAppearanceChanged: (darkTheme: Boolean) -> Unit,
  content: @Composable () -> Unit,
) {
  val settings by ZeroStudioThemePreferenceStore.observe(applicationContext)
    .collectAsStateWithLifecycle()
  val appLocale by ComposeActivityLocaleController.locale.collectAsStateWithLifecycle()
  val systemDark = isSystemInDarkTheme()
  val darkTheme = when (settings.colorMode) {
    ZeroStudioColorMode.SYSTEM -> systemDark
    ZeroStudioColorMode.LIGHT -> false
    ZeroStudioColorMode.DARK -> true
  }
  val currentWindowLayoutInfo by windowLayoutInfo.collectAsStateWithLifecycle()
  val hasSeparatingHinge = currentWindowLayoutInfo?.displayFeatures?.any { feature ->
    feature is FoldingFeature && feature.isSeparating
  } == true

  SideEffect {
    onSystemBarAppearanceChanged(darkTheme)
  }

  ComposeActivityInsetsController.Provide {
    ZeroStudioTheme(
      colorMode = settings.colorMode,
      preset = settings.preset,
      monet = settings.monet,
      dynamicColor = settings.dynamicColor,
      amoledDark = settings.amoledDark,
      seedColor = settings.customSeedColor,
    ) {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val adaptiveInfo = AdaptiveWindowInfo(
          widthClass = calculateWindowWidthClass(maxWidth),
          heightClass = calculateWindowHeightClass(maxHeight),
          isLandscape = maxWidth > maxHeight,
          hasSeparatingHinge = hasSeparatingHinge,
        )
        CompositionLocalProvider(
          LocalHasSeparatingHinge provides hasSeparatingHinge,
          LocalWindowLayoutInfo provides currentWindowLayoutInfo,
          LocalAdaptiveWindowInfo provides adaptiveInfo,
          LocalComposeAppLocale provides appLocale,
        ) {
          Surface(modifier = Modifier.fillMaxSize()) {
            content()
          }
        }
      }
    }
  }
}
