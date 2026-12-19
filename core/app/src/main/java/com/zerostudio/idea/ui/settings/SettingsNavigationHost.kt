/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ExperimentalActivityApi
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.blankj.utilcode.util.ClipboardUtils
import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.ui.about.AboutScreen
import com.zerostudio.idea.utils.BuildInfoUtils
import androidx.compose.ui.unit.dp
import androidx.preference.Preference
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioAdaptiveNavigationScaffold
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioNavigationItem
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import com.zerostudio.idea.preferences.IDEPreferences
import com.zerostudio.idea.preferences.IPreference
import com.zerostudio.idea.preferences.IPreferenceGroup
import com.zerostudio.idea.preferences.SwitchPreference

private const val PERSONALIZATION_KEY = "zerostudio_personalization"
private const val ABOUT_PREFERENCE_KEY = "idepref_about"
private val PERSONALIZATION_PREFERENCE_KEYS = setOf(
  GeneralPreferences.SELECTED_THEME,
  GeneralPreferences.UI_MODE,
  GeneralPreferences.DYNAMIC_COLOR_ENABLED
)

@OptIn(ExperimentalActivityApi::class)
@Composable
fun SettingsNavigationHost(onExit: () -> Unit) {
  val context = LocalContext.current
  val rootGroups = remember {
    IDEPreferences.children.filterIsInstance<IPreferenceGroup>()
  }
  val rootItems = remember(rootGroups) {
    rootGroups.map { group ->
      ZeroStudioNavigationItem(
        key = group.key,
        label = context.getString(group.title),
        icon = when {
          group.key.contains("privacy", ignoreCase = true) -> Icons.Rounded.PrivacyTip
          group.key.contains("developer", ignoreCase = true) -> Icons.Rounded.Code
          group.key.contains("about", ignoreCase = true) -> Icons.Rounded.Info
          else -> Icons.Rounded.Settings
        }
      )
    } + ZeroStudioNavigationItem(
      key = PERSONALIZATION_KEY,
      label = "个性化",
      icon = Icons.Rounded.Palette
    )
  }

  var selectedRootKey by rememberSaveable {
    mutableStateOf(rootGroups.firstOrNull()?.key ?: PERSONALIZATION_KEY)
  }
  var previousRootKey by rememberSaveable { mutableStateOf(selectedRootKey) }
  var showAboutScreen by rememberSaveable { mutableStateOf(false) }
  val stack = remember { mutableStateListOf<IPreferenceGroup>() }
  var refreshToken by remember { mutableIntStateOf(0) }
  var predictiveBackEnabled by rememberSaveable { mutableStateOf(GeneralPreferences.predictiveBackEnabled) }
  var backProgress by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

  val isPersonalization = selectedRootKey == PERSONALIZATION_KEY
  val selectedRoot = rootGroups.firstOrNull { it.key == selectedRootKey } ?: rootGroups.firstOrNull()
  val currentGroup = stack.lastOrNull() ?: selectedRoot
  val title = when {
    showAboutScreen -> "关于"
    isPersonalization -> "个性化"
    else -> currentGroup?.let { context.getString(it.title) } ?: "设置"
  }
  val canNavigateBack = showAboutScreen || stack.isNotEmpty() || isPersonalization

  fun navigateBack() {
    when {
      showAboutScreen -> {
        showAboutScreen = false
        selectedRootKey = previousRootKey
      }
      stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
      isPersonalization -> selectedRootKey = previousRootKey
      else -> onExit()
    }
  }

  PredictiveBackHandler(enabled = canNavigateBack && predictiveBackEnabled) { progress ->
    try {
      progress.collect { event -> backProgress = event.progress }
      navigateBack()
    } catch (cancelled: CancellationException) {
      throw cancelled
    } finally {
      backProgress = 0f
    }
  }
  BackHandler(enabled = canNavigateBack && !predictiveBackEnabled) {
    navigateBack()
  }

  ZeroStudioAdaptiveNavigationScaffold(
    title = title,
    items = rootItems,
    selectedKey = selectedRootKey,
    onSelected = { key ->
      when {
        key == PERSONALIZATION_KEY -> {
          previousRootKey = selectedRootKey
          selectedRootKey = key
          showAboutScreen = false
        }
        key.contains("about", ignoreCase = true) -> {
          previousRootKey = selectedRootKey
          selectedRootKey = key
          showAboutScreen = true
        }
        else -> {
          selectedRootKey = key
          showAboutScreen = false
        }
      }
      stack.clear()
    },
    navigationIcon = {
      if (canNavigateBack) {
        IconButton(onClick = ::navigateBack) {
          Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
        }
      }
    },
    navigationHeader = {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Text("ZeroStudio", style = MaterialTheme.typography.titleLarge)
        Text("设置中心", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  ) { padding ->
    androidx.compose.foundation.layout.Box(
      modifier = Modifier
        .padding(padding)
        .fillMaxSize()
        .graphicsLayer {
          val progress = backProgress.coerceIn(0f, 1f)
          val scale = 1f - (0.018f * progress)
          scaleX = scale
          scaleY = scale
          translationX = size.width * 0.055f * progress
        }
    ) {
    when {
      showAboutScreen -> AboutScreen(
        onBack = ::navigateBack,
        onOpenUrl = { url ->
          runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(context, it.message ?: "无法打开链接", Toast.LENGTH_SHORT).show() }
        },
        onOpenEmail = {
          runCatching {
            context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BaseApplication.EMAIL}")))
          }.onFailure {
            Toast.makeText(context, "没有可用的邮件应用", Toast.LENGTH_SHORT).show()
          }
        },
        onCopyBuildInfo = {
          ClipboardUtils.copyText(BuildInfoUtils.getBuildInfoHeader())
          Toast.makeText(context, "构建信息已复制", Toast.LENGTH_SHORT).show()
        },
        showTopBar = false
      )
      isPersonalization -> PersonalizationScreen(onPredictiveBackChanged = { predictiveBackEnabled = it })
      currentGroup != null -> SettingsPreferenceGroupPage(
        group = currentGroup,
        refreshToken = refreshToken,
        modifier = Modifier,
        onOpenGroup = { stack.add(it) },
        onOpenPersonalization = {
          previousRootKey = selectedRootKey
          selectedRootKey = PERSONALIZATION_KEY
          stack.clear()
        },
        onOpenAbout = {
          previousRootKey = selectedRootKey
          showAboutScreen = true
        },
        onChanged = { refreshToken++ }
      )
      else -> Text("没有可显示的设置项")
    }
    }
  }
}

@Composable
private fun SettingsPreferenceGroupPage(
  group: IPreferenceGroup,
  refreshToken: Int,
  modifier: Modifier = Modifier,
  onOpenGroup: (IPreferenceGroup) -> Unit,
  onOpenPersonalization: () -> Unit,
  onOpenAbout: () -> Unit,
  onChanged: () -> Unit
) {
  val children = remember(group, group.children.size, refreshToken) { group.children.toList() }
  Column(
    modifier = modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    var personalizationEntryAdded = false
    children.forEach { preference ->
      when {
        preference is IPreferenceGroup ->
          SettingsGroupRow(preference, onClick = { onOpenGroup(preference) })
        preference.key in PERSONALIZATION_PREFERENCE_KEYS -> {
          if (!personalizationEntryAdded) {
            SettingsNavigationRow(
              title = "个性化",
              summary = "主题颜色、白昼/黑昼模式、动态取色与界面外观",
              onClick = onOpenPersonalization
            )
            personalizationEntryAdded = true
          }
        }
        else -> SettingsPreferenceRow(
          preference,
          onOpenAbout = onOpenAbout,
          onChanged = onChanged
        )
      }
    }
  }
}

@Composable
private fun SettingsGroupRow(group: IPreferenceGroup, onClick: () -> Unit) {
  val context = LocalContext.current
  val preference = remember(group) { group.onCreateView(context) }
  val title = preference.title?.toString() ?: context.getString(group.title)
  val summary = preference.summary?.toString()
    ?: group.summary?.let { runCatching { context.getString(it) }.getOrNull() }.orEmpty()

  SettingsNavigationRow(
    title = title,
    summary = summary,
    onClick = onClick
  )
}

@Composable
private fun SettingsPreferenceRow(preference: IPreference, onOpenAbout: () -> Unit, onChanged: () -> Unit) {
  val context = LocalContext.current
  val androidPreference = remember(preference) { preference.onCreateView(context) }
  val title = androidPreference.title?.toString() ?: context.getString(preference.title)
  val summary = androidPreference.summary?.toString()
    ?: preference.summary?.let { runCatching { context.getString(it) }.getOrNull() }.orEmpty()

  if (preference is SwitchPreference) {
    var checked by remember(preference.key) { mutableStateOf(preference.getValue?.invoke() == true) }
    SettingsPreferenceCard(
      title = title,
      summary = summary,
      trailing = {
        Switch(
          checked = checked,
          onCheckedChange = { value ->
            preference.setValue?.invoke(value)
            checked = value
            onChanged()
          }
        )
      }
    )
  } else {
    SettingsNavigationRow(
      title = title,
      summary = summary,
      onClick = {
        if (preference.key == ABOUT_PREFERENCE_KEY) onOpenAbout()
        else androidPreference.performClick()
        onChanged()
      }
    )
  }
}

@Composable
private fun SettingsNavigationRow(title: String, summary: String, onClick: () -> Unit) {
  SettingsPreferenceCard(
    title = title,
    summary = summary,
    onClick = onClick,
    trailing = {
      Icon(
        Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  )
}

@Composable
private fun SettingsPreferenceCard(
  title: String,
  summary: String,
  onClick: (() -> Unit)? = null,
  trailing: @Composable () -> Unit
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainerLow)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .padding(horizontal = 14.dp, vertical = 13.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      if (summary.isNotBlank()) {
        Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    trailing()
  }
}
