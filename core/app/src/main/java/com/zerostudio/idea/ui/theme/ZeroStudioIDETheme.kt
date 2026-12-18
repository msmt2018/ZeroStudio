/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.theme

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioMonetTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioPresetTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemePreferenceStore
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.ui.themes.IDETheme
import com.zerostudio.idea.ui.themes.IThemeManager

@Composable
fun ZeroStudioIDETheme(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val saved = ZeroStudioThemePreferenceStore.read(context)
  val ideTheme = IThemeManager.getInstance().getCurrentTheme()
  val colorMode = when (GeneralPreferences.uiMode) {
    AppCompatDelegate.MODE_NIGHT_NO -> ZeroStudioColorMode.LIGHT
    AppCompatDelegate.MODE_NIGHT_YES -> ZeroStudioColorMode.DARK
    else -> ZeroStudioColorMode.SYSTEM
  }
  val monet = ideTheme.toZeroStudioMonet()
  val preset = ideTheme.toZeroStudioPreset()
  val seed = saved.customSeedColor ?: ideTheme.schemeLight?.primary ?: preset.seed

  ZeroStudioTheme(
    colorMode = colorMode,
    preset = preset,
    monet = monet,
    dynamicColor = ideTheme.isDynamic,
    amoledDark = saved.amoledDark,
    seedColor = seed,
    content = content
  )
}

private fun IDETheme.toZeroStudioPreset(): ZeroStudioPresetTheme = when (this) {
  IDETheme.BLUE_WAVE, IDETheme.AZURE_SKY -> ZeroStudioPresetTheme.BAY
  IDETheme.SUNNY_GLOW, IDETheme.GOLDEN_HOUR -> ZeroStudioPresetTheme.AUTUMN
  IDETheme.STYLE_VSCODE, IDETheme.SLATE_GREY, IDETheme.INK_PAPER -> ZeroStudioPresetTheme.NEUTRAL
  IDETheme.CRIMSON_RED, IDETheme.CARBON_RED -> ZeroStudioPresetTheme.CRIMSON
  IDETheme.ROYAL_AMETHYST, IDETheme.ELECTRIC_VIOLET, IDETheme.LAVENDER_BLUSH -> ZeroStudioPresetTheme.VIOLET
  IDETheme.MINTY_FRESH, IDETheme.ZEN_MATCHA, IDETheme.FOREST_MOSS -> ZeroStudioPresetTheme.MEADOW
  IDETheme.SAKURA_PINK -> ZeroStudioPresetTheme.SAKURA
  IDETheme.AUTUMN_BREEZE, IDETheme.COFFEE_ROAST -> ZeroStudioPresetTheme.AMBER
  IDETheme.CORAL_REEF, IDETheme.VOLCANIC_MAGMA -> ZeroStudioPresetTheme.CORAL
  IDETheme.NORDIC_FROST, IDETheme.ARCTIC_ICE -> ZeroStudioPresetTheme.ICE
  IDETheme.OCEANIC_ABYSS, IDETheme.MIDNIGHT_SUN, IDETheme.DEEP_SPACE -> ZeroStudioPresetTheme.INDIGO
  IDETheme.CYBER_NEON, IDETheme.NEON_SYNTH, IDETheme.TOXIC_LIME -> ZeroStudioPresetTheme.TEAL
  else -> ZeroStudioPresetTheme.CLAUDE
}

private fun IDETheme.toZeroStudioMonet(): ZeroStudioMonetTheme? = when (this) {
  IDETheme.MONET_ROSE -> ZeroStudioMonetTheme.ROSE
  IDETheme.MONET_PEACH -> ZeroStudioMonetTheme.PEACH
  IDETheme.MONET_AMBER -> ZeroStudioMonetTheme.AMBER
  IDETheme.MONET_LIME -> ZeroStudioMonetTheme.LIME
  IDETheme.MONET_SAGE -> ZeroStudioMonetTheme.SAGE
  IDETheme.MONET_TEAL -> ZeroStudioMonetTheme.TEAL
  IDETheme.MONET_SKY -> ZeroStudioMonetTheme.SKY
  IDETheme.MONET_INDIGO -> ZeroStudioMonetTheme.INDIGO
  IDETheme.MONET_PLUM -> ZeroStudioMonetTheme.PLUM
  IDETheme.MONET_FUCHSIA -> ZeroStudioMonetTheme.FUCHSIA
  else -> null
}
