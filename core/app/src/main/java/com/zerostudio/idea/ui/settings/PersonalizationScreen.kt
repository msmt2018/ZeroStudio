/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.weight
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioTwoPaneLayout
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioWindowClass
import com.zerostudio.idea.common.compose.adaptive.rememberZeroStudioWindowClass
import com.zerostudio.idea.common.compose.theme.ZeroStudioColorMode
import com.zerostudio.idea.common.compose.theme.ZeroStudioMonetTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioPresetTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioTheme
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemePreferenceStore
import com.zerostudio.idea.common.compose.theme.ZeroStudioThemeSettings
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.ui.themes.IDETheme
import com.zerostudio.idea.ui.themes.IThemeManager
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalizationScreen(onPredictiveBackChanged: (Boolean) -> Unit = {}) {
  val context = LocalContext.current
  val activity = context as? Activity
  val haptic = LocalHapticFeedback.current
  var settings by remember {
    mutableStateOf(ZeroStudioThemePreferenceStore.read(context).synchronizedWithLegacy())
  }
  var showCreateDialog by rememberSaveable { mutableStateOf(false) }
  var customName by rememberSaveable { mutableStateOf(settings.customThemeName) }
  var customHex by rememberSaveable { mutableStateOf("#6750A4") }

  fun updateSettings(next: ZeroStudioThemeSettings, legacyTheme: IDETheme? = null) {
    settings = next
    ZeroStudioThemePreferenceStore.write(context, next)
    val mode = when (next.colorMode) {
      ZeroStudioColorMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
      ZeroStudioColorMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
      ZeroStudioColorMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
    }
    GeneralPreferences.uiMode = mode
    AppCompatDelegate.setDefaultNightMode(mode)
    legacyTheme?.let {
      GeneralPreferences.selectedTheme = it.name
      activity?.let { host -> IThemeManager.getInstance().applyTheme(host) }
    }
  }

  val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
    if (uri != null) {
      runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
          ?: error("无法读取主题文件")
      }.mapCatching { raw ->
        val json = JSONObject(raw)
        val name = json.optString("name", "导入主题")
        val seedText = json.optString("primary", json.optString("seedColor", json.optString("seed")))
        val seed = Color(AndroidColor.parseColor(seedText))
        name to seed
      }.onSuccess { (name, seed) ->
        val next = settings.copy(
          preset = ZeroStudioPresetTheme.CLAUDE,
          monet = null,
          dynamicColor = false,
          customThemeName = name,
          customSeedArgb = seed.value.toLong()
        )
        updateSettings(next, IDETheme.DEFAULT)
        Toast.makeText(context, "主题已导入：$name", Toast.LENGTH_SHORT).show()
      }.onFailure {
        Toast.makeText(context, "主题导入失败：${it.message}", Toast.LENGTH_LONG).show()
      }
    }
  }

  ZeroStudioTheme(
    colorMode = settings.colorMode,
    preset = settings.preset,
    monet = settings.monet,
    dynamicColor = settings.dynamicColor,
    amoledDark = settings.amoledDark,
    seedColor = settings.customSeedColor
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      PersonalizationHeader(
        selectedName = settings.customThemeName.takeIf { settings.customSeedArgb != null }
          ?: settings.monet?.label
          ?: settings.preset.label
      )

      ColorModeSection(
        selected = settings.colorMode,
        onSelected = { mode ->
          haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
          updateSettings(settings.copy(colorMode = mode))
        }
      )

      ThemeSystemOptions(
        dynamicColor = settings.dynamicColor,
        amoledDark = settings.amoledDark,
        isDark = settings.colorMode == ZeroStudioColorMode.DARK ||
          (settings.colorMode == ZeroStudioColorMode.SYSTEM && androidx.compose.foundation.isSystemInDarkTheme()),
        onDynamicColorChanged = { enabled ->
          val target = if (enabled) IDETheme.MATERIAL_YOU else settings.preset.toIdeTheme()
          updateSettings(
            settings.copy(dynamicColor = enabled, monet = null, customSeedArgb = null),
            target
          )
        },
        onAmoledChanged = { enabled ->
          updateSettings(settings.copy(amoledDark = enabled))
        }
      )

      val windowClass = rememberZeroStudioWindowClass()
      if (windowClass == ZeroStudioWindowClass.EXPANDED) {
        ZeroStudioTwoPaneLayout(
          masterWidth = 430.dp,
          master = {
            Column(
              modifier = Modifier.verticalScroll(rememberScrollState()).padding(end = 12.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
              ThemePresetSection(
                settings = settings,
                onSelect = { theme ->
                  val next = settings.copy(
                    preset = theme.toZeroStudioPreset(),
                    monet = null,
                    dynamicColor = false,
                    customThemeName = "",
                    customSeedArgb = null
                  )
                  updateSettings(next, theme)
                }
              )
              MonetThemeSection(
                selected = settings.monet,
                onSelect = { monet ->
                  updateSettings(
                    settings.copy(monet = monet, dynamicColor = false, customSeedArgb = null),
                    monet.toIdeTheme()
                  )
                }
              )
            }
          },
          detail = {
            Column(
              modifier = Modifier.verticalScroll(rememberScrollState()).padding(start = 14.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
              CustomThemeSection(
                customThemeName = settings.customThemeName,
                customSeedColor = settings.customSeedColor,
                onImport = { importLauncher.launch(arrayOf("application/json")) },
                onCreate = { showCreateDialog = true }
              )
              ThemePreviewCard(settings = settings)
            }
          }
        )
      } else {
        ThemePresetSection(
          settings = settings,
          onSelect = { theme ->
            val next = settings.copy(
              preset = theme.toZeroStudioPreset(),
              monet = null,
              dynamicColor = false,
              customThemeName = "",
              customSeedArgb = null
            )
            updateSettings(next, theme)
          }
        )
        MonetThemeSection(
          selected = settings.monet,
          onSelect = { monet ->
            updateSettings(
              settings.copy(monet = monet, dynamicColor = false, customSeedArgb = null),
              monet.toIdeTheme()
            )
          }
        )
        CustomThemeSection(
          customThemeName = settings.customThemeName,
          customSeedColor = settings.customSeedColor,
          onImport = { importLauncher.launch(arrayOf("application/json")) },
          onCreate = { showCreateDialog = true }
        )
        ThemePreviewCard(settings = settings)
      }
    }

    PredictiveBackPreference(onChanged = onPredictiveBackChanged)

    if (showCreateDialog) {
      AlertDialog(
        onDismissRequest = { showCreateDialog = false },
        title = { Text("创建自定义主题") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
              value = customName,
              onValueChange = { customName = it },
              label = { Text("主题名称") },
              singleLine = true
            )
            OutlinedTextField(
              value = customHex,
              onValueChange = { customHex = it },
              label = { Text("主色 HEX") },
              placeholder = { Text("#6750A4") },
              singleLine = true
            )
          }
        },
        confirmButton = {
          TextButton(onClick = {
            runCatching { Color(AndroidColor.parseColor(customHex.trim())) }
              .onSuccess { color ->
                val next = settings.copy(
                  preset = ZeroStudioPresetTheme.CLAUDE,
                  monet = null,
                  dynamicColor = false,
                  customThemeName = customName.ifBlank { "自定义主题" },
                  customSeedArgb = color.value.toLong()
                )
                updateSettings(next, IDETheme.DEFAULT)
                showCreateDialog = false
              }
              .onFailure {
                Toast.makeText(context, "颜色格式无效，请使用 #RRGGBB 或 #AARRGGBB。", Toast.LENGTH_SHORT).show()
              }
          }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("取消") }
        }
      )
    }
  }
}

@Composable
private fun PersonalizationHeader(selectedName: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Box(
        modifier = Modifier
          .size(42.dp)
          .clip(RoundedCornerShape(13.dp))
          .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
      ) {
        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
      }
      Column {
        Text("个性化", style = MaterialTheme.typography.headlineMedium)
        Text("当前主题 · $selectedName", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ColorModeSection(selected: ZeroStudioColorMode, onSelected: (ZeroStudioColorMode) -> Unit) {
  SettingsSectionCard(title = "颜色模式", subtitle = "选择应用的整体明暗模式", icon = Icons.Rounded.DarkMode) {
    val modes = listOf(
      ZeroStudioColorMode.SYSTEM to "跟随系统",
      ZeroStudioColorMode.LIGHT to "白昼",
      ZeroStudioColorMode.DARK to "黑昼"
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
      modes.forEachIndexed { index, (mode, label) ->
        SegmentedButton(
          selected = selected == mode,
          onClick = { onSelected(mode) },
          shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
        ) { Text(label) }
      }
    }
  }
}

@Composable
private fun ThemeSystemOptions(
  dynamicColor: Boolean,
  amoledDark: Boolean,
  isDark: Boolean,
  onDynamicColorChanged: (Boolean) -> Unit,
  onAmoledChanged: (Boolean) -> Unit
) {
  SettingsSectionCard(title = "系统取色与显示", subtitle = "动态颜色、纯黑背景与 Material You", icon = Icons.Rounded.Wallpaper) {
    SettingsSwitchRow(
      title = "Material You 动态取色",
      summary = "使用 Android 系统壁纸生成的动态配色",
      checked = dynamicColor,
      enabled = android.os.Build.VERSION.SDK_INT >= 31,
      onCheckedChange = onDynamicColorChanged
    )
    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    SettingsSwitchRow(
      title = "AMOLED 纯黑模式",
      summary = if (isDark) "将暗色背景压到纯黑，减少 OLED 屏幕发光" else "仅在黑昼模式下生效",
      checked = amoledDark,
      enabled = isDark,
      onCheckedChange = onAmoledChanged
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemePresetSection(
  settings: ZeroStudioThemeSettings,
  onSelect: (IDETheme) -> Unit
) {
  val context = LocalContext.current
  val themes = IDETheme.entries.filter { !it.isDynamic && !it.name.startsWith("MONET_") }
  SettingsSectionCard(title = "预设主题", subtitle = "选择 ZeroStudio 的基础色彩方案", icon = Icons.Rounded.ColorLens) {
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      themes.forEach { theme ->
        val selected = GeneralPreferences.selectedTheme == theme.name && settings.customSeedArgb == null
        ThemeSwatch(
          title = context.getString(theme.title),
          color = theme.seedColor(),
          selected = selected,
          onClick = { onSelect(theme) }
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonetThemeSection(
  selected: ZeroStudioMonetTheme?,
  onSelect: (ZeroStudioMonetTheme) -> Unit
) {
  SettingsSectionCard(title = "莫奈主题", subtitle = "基于柔和色彩组合的主题变体", icon = Icons.Rounded.Palette) {
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      ZeroStudioMonetTheme.entries.forEach { theme ->
        ThemeSwatch(
          title = theme.label,
          color = theme.primary,
          selected = selected == theme,
          onClick = { onSelect(theme) }
        )
      }
    }
  }
}

@Composable
private fun CustomThemeSection(
  customThemeName: String,
  customSeedColor: Color?,
  onImport: () -> Unit,
  onCreate: () -> Unit
) {
  SettingsSectionCard(title = "自定义主题", subtitle = "导入主题 JSON 或创建自己的配色", icon = Icons.Rounded.Add) {
    if (customSeedColor != null) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(customSeedColor))
        Text(customThemeName.ifBlank { "自定义主题" }, style = MaterialTheme.typography.titleSmall)
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      androidx.compose.material3.OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
        Icon(Icons.Rounded.FileOpen, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("导入主题")
      }
      androidx.compose.material3.Button(onClick = onCreate, modifier = Modifier.weight(1f)) {
        Icon(Icons.Rounded.Add, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("创建主题")
      }
    }
  }
}

@Composable
private fun ThemePreviewCard(settings: ZeroStudioThemeSettings) {
  SettingsSectionCard(title = "主题预览", subtitle = "所选颜色即时应用于当前设置界面", icon = Icons.Rounded.ColorLens) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.surfaceContainerHigh
      ).forEach { color ->
        Box(
          modifier = Modifier
            .weight(1f)
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color)
        )
      }
    }
    Text(
      settings.customThemeName.takeIf { settings.customSeedArgb != null }
        ?: settings.monet?.label
        ?: settings.preset.label,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}

@Composable
private fun ThemeSwatch(title: String, color: Color, selected: Boolean, onClick: () -> Unit) {
  Column(
    modifier = Modifier
      .width(112.dp)
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick)
      .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
      .border(
        width = if (selected) 1.5.dp else 1.dp,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp)
      )
      .padding(9.dp),
    verticalArrangement = Arrangement.spacedBy(7.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Box(Modifier.size(28.dp).clip(CircleShape).background(color))
      if (selected) Icon(Icons.Rounded.Check, contentDescription = "已选择", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
    }
    Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 2, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
  }
}

@Composable
private fun SettingsSectionCard(
  title: String,
  subtitle: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  content: @Composable () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
          Text(title, style = MaterialTheme.typography.titleMedium)
          Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      content()
    }
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  summary: String,
  checked: Boolean,
  enabled: Boolean = true,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
  }
}

private fun ZeroStudioThemeSettings.synchronizedWithLegacy(): ZeroStudioThemeSettings {
  val current = IDETheme.safeValueOf(GeneralPreferences.selectedTheme)
  val mode = when (GeneralPreferences.uiMode) {
    AppCompatDelegate.MODE_NIGHT_NO -> ZeroStudioColorMode.LIGHT
    AppCompatDelegate.MODE_NIGHT_YES -> ZeroStudioColorMode.DARK
    else -> ZeroStudioColorMode.SYSTEM
  }
  return copy(
    colorMode = mode,
    dynamicColor = current.isDynamic,
    monet = current.toMonet()
  )
}

private fun IDETheme.toMonet(): ZeroStudioMonetTheme? = when (this) {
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

private fun ZeroStudioPresetTheme.toIdeTheme(): IDETheme = when (this) {
  ZeroStudioPresetTheme.SAKURA -> IDETheme.SAKURA_PINK
  ZeroStudioPresetTheme.BAY -> IDETheme.BLUE_WAVE
  ZeroStudioPresetTheme.MEADOW -> IDETheme.MINTY_FRESH
  ZeroStudioPresetTheme.AUTUMN -> IDETheme.AUTUMN_BREEZE
  ZeroStudioPresetTheme.CORAL -> IDETheme.CORAL_REEF
  ZeroStudioPresetTheme.VIOLET -> IDETheme.ROYAL_AMETHYST
  ZeroStudioPresetTheme.TEAL -> IDETheme.MONET_TEAL
  ZeroStudioPresetTheme.CRIMSON -> IDETheme.CRIMSON_RED
  ZeroStudioPresetTheme.INDIGO -> IDETheme.AZURE_SKY
  ZeroStudioPresetTheme.ICE -> IDETheme.ARCTIC_ICE
  ZeroStudioPresetTheme.NEUTRAL -> IDETheme.SLATE_GREY
  ZeroStudioPresetTheme.MINIMAL -> IDETheme.INK_PAPER
  ZeroStudioPresetTheme.POLAR -> IDETheme.NORDIC_FROST
  ZeroStudioPresetTheme.AMBER -> IDETheme.COFFEE_ROAST
  ZeroStudioPresetTheme.GOLD -> IDETheme.GOLDEN_HOUR
  ZeroStudioPresetTheme.CLAUDE -> IDETheme.DEFAULT
}

private fun IDETheme.toZeroStudioPreset(): ZeroStudioPresetTheme = when (this) {
  IDETheme.SAKURA_PINK -> ZeroStudioPresetTheme.SAKURA
  IDETheme.BLUE_WAVE, IDETheme.AZURE_SKY -> ZeroStudioPresetTheme.BAY
  IDETheme.MINTY_FRESH, IDETheme.ZEN_MATCHA, IDETheme.FOREST_MOSS -> ZeroStudioPresetTheme.MEADOW
  IDETheme.SUNNY_GLOW, IDETheme.AUTUMN_BREEZE -> ZeroStudioPresetTheme.AUTUMN
  IDETheme.CORAL_REEF, IDETheme.VOLCANIC_MAGMA -> ZeroStudioPresetTheme.CORAL
  IDETheme.ROYAL_AMETHYST, IDETheme.ELECTRIC_VIOLET, IDETheme.LAVENDER_BLUSH -> ZeroStudioPresetTheme.VIOLET
  IDETheme.MONET_TEAL -> ZeroStudioPresetTheme.TEAL
  IDETheme.CRIMSON_RED, IDETheme.CARBON_RED -> ZeroStudioPresetTheme.CRIMSON
  IDETheme.ARCTIC_ICE, IDETheme.NORDIC_FROST -> ZeroStudioPresetTheme.ICE
  IDETheme.SLATE_GREY, IDETheme.INK_PAPER -> ZeroStudioPresetTheme.NEUTRAL
  IDETheme.COFFEE_ROAST -> ZeroStudioPresetTheme.AMBER
  IDETheme.GOLDEN_HOUR -> ZeroStudioPresetTheme.GOLD
  else -> ZeroStudioPresetTheme.CLAUDE
}

private fun ZeroStudioMonetTheme.toIdeTheme(): IDETheme = when (this) {
  ZeroStudioMonetTheme.ROSE, ZeroStudioMonetTheme.LILY, ZeroStudioMonetTheme.GIVERNY -> IDETheme.MONET_ROSE
  ZeroStudioMonetTheme.PEACH, ZeroStudioMonetTheme.SUNRISE -> IDETheme.MONET_PEACH
  ZeroStudioMonetTheme.AMBER, ZeroStudioMonetTheme.HAYSTACK, ZeroStudioMonetTheme.VENICE -> IDETheme.MONET_AMBER
  ZeroStudioMonetTheme.LIME -> IDETheme.MONET_LIME
  ZeroStudioMonetTheme.SAGE -> IDETheme.MONET_SAGE
  ZeroStudioMonetTheme.TEAL -> IDETheme.MONET_TEAL
  ZeroStudioMonetTheme.SKY -> IDETheme.MONET_SKY
  ZeroStudioMonetTheme.INDIGO, ZeroStudioMonetTheme.ROUEN -> IDETheme.MONET_INDIGO
  ZeroStudioMonetTheme.PLUM -> IDETheme.MONET_PLUM
  ZeroStudioMonetTheme.FUCHSIA -> IDETheme.MONET_FUCHSIA
}

private fun IDETheme.seedColor(): Color = schemeLight?.primary ?: when (this) {
  IDETheme.BLUE_WAVE -> Color(0xFF4378A2)
  IDETheme.SUNNY_GLOW, IDETheme.GOLDEN_HOUR -> Color(0xFFE6A938)
  IDETheme.CRIMSON_RED, IDETheme.CARBON_RED -> Color(0xFFB83B5E)
  IDETheme.ROYAL_AMETHYST, IDETheme.ELECTRIC_VIOLET -> Color(0xFF7C4DFF)
  IDETheme.MINTY_FRESH, IDETheme.ZEN_MATCHA, IDETheme.FOREST_MOSS -> Color(0xFF627F55)
  IDETheme.SAKURA_PINK -> Color(0xFFF2B8C6)
  IDETheme.AUTUMN_BREEZE, IDETheme.COFFEE_ROAST -> Color(0xFF9C6644)
  IDETheme.CORAL_REEF, IDETheme.VOLCANIC_MAGMA -> Color(0xFFE86A42)
  IDETheme.AZURE_SKY, IDETheme.OCEANIC_ABYSS -> Color(0xFF3B4CCA)
  IDETheme.ARCTIC_ICE, IDETheme.NORDIC_FROST -> Color(0xFF56CFE1)
  IDETheme.MONET_ROSE -> Color(0xFFB85A76)
  IDETheme.MONET_PEACH -> Color(0xFFD97B48)
  IDETheme.MONET_AMBER -> Color(0xFF9B6B32)
  IDETheme.MONET_LIME -> Color(0xFF6D8B45)
  IDETheme.MONET_SAGE -> Color(0xFF66846B)
  IDETheme.MONET_TEAL -> Color(0xFF2A8C82)
  IDETheme.MONET_SKY -> Color(0xFF4B83A8)
  IDETheme.MONET_INDIGO -> Color(0xFF4B5C9C)
  IDETheme.MONET_PLUM -> Color(0xFF76517F)
  IDETheme.MONET_FUCHSIA -> Color(0xFF9A4D83)
  else -> Color(0xFF6750A4)
}
