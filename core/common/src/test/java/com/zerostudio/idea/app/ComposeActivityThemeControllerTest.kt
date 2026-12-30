/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemeSettings
import org.junit.Test

class ComposeActivityThemeControllerTest {

  @Test
  fun systemModeFollowsPlatformAppearance() {
    val settings = ZeroStudioThemeSettings(colorMode = ZeroStudioColorMode.SYSTEM)

    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = false, sdkInt = 35)
        .darkTheme
    ).isFalse()
    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = true, sdkInt = 35)
        .darkTheme
    ).isTrue()
  }

  @Test
  fun explicitLightAndDarkModesOverrideSystemAppearance() {
    val light = ZeroStudioThemeSettings(colorMode = ZeroStudioColorMode.LIGHT)
    val dark = ZeroStudioThemeSettings(colorMode = ZeroStudioColorMode.DARK)

    assertThat(
      ComposeActivityThemeController.resolvePolicy(light, systemDark = true, sdkInt = 35)
        .darkTheme
    ).isFalse()
    assertThat(
      ComposeActivityThemeController.resolvePolicy(dark, systemDark = false, sdkInt = 35)
        .darkTheme
    ).isTrue()
  }

  @Test
  fun dynamicColorIsDisabledBelowAndroid12AndEnabledFromApi31() {
    val settings = ZeroStudioThemeSettings(dynamicColor = true)

    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = false, sdkInt = 30)
        .dynamicColor
    ).isFalse()
    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = false, sdkInt = 31)
        .dynamicColor
    ).isTrue()
  }

  @Test
  fun amoledModeOnlyAppliesWhenResolvedThemeIsDark() {
    val settings = ZeroStudioThemeSettings(
      colorMode = ZeroStudioColorMode.SYSTEM,
      amoledDark = true,
    )

    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = false, sdkInt = 35)
        .amoledDark
    ).isFalse()
    assertThat(
      ComposeActivityThemeController.resolvePolicy(settings, systemDark = true, sdkInt = 35)
        .amoledDark
    ).isTrue()
  }

  @Test
  fun contrastRatioForBlackAndWhiteIsTwentyOne() {
    assertThat(WcagAaContrastAuditor.contrastRatio(Color.White, Color.Black))
      .isWithin(0.0001)
      .of(21.0)
  }

  @Test
  fun translucentForegroundIsCompositedBeforeContrastCalculation() {
    val ratio = WcagAaContrastAuditor.contrastRatio(
      foreground = Color.White.copy(alpha = 0.5f),
      background = Color.Black,
    )

    assertThat(ratio).isGreaterThan(5.0)
    assertThat(ratio).isLessThan(5.5)
  }

  @Test
  fun materialTextRoleAuditIdentifiesLowContrastPairs() {
    val scheme = lightColorScheme(
      primary = Color(0xFFEEEEEE),
      onPrimary = Color.White,
    )

    val report = WcagAaContrastAuditor.audit(scheme)
    val primaryPair = report.pairs.single { it.role == "primary/onPrimary" }

    assertThat(primaryPair.passesAa).isFalse()
    assertThat(report.passesAa).isFalse()
    assertThat(report.failures).contains(primaryPair)
  }
}
