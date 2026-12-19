/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commit
import com.zerostudio.idea.common.ui.theme.ZeroStudioTheme
import com.zerostudio.idea.fragments.IDEPreferencesFragment
import com.zerostudio.idea.preferences.IPreference
import com.zerostudio.idea.preferences.ProjectSettingPreferencesScreen
import com.zerostudio.idea.ui.adaptive.HingeAwareTwoPane
import com.zerostudio.idea.ui.adaptive.rememberWindowFoldingInfo

private enum class SettingsDestination(val label: String) {
  GENERAL("General"),
  EDITOR("Editor"),
  PROJECT("Project"),
  BUILD_RUN("Build & Run"),
  SDK_MANAGER("SDK Manager"),
  PRIVACY("Privacy"),
  DEVELOPER("Developer options"),
  ABOUT("About"),
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
  val activity = LocalContext.current.findFragmentActivity()
  val foldingInfo = rememberWindowFoldingInfo(activity)
  var destination by remember { mutableStateOf(SettingsDestination.GENERAL) }
  val containerId = remember { View.generateViewId() }

  BackHandler(enabled = destination != SettingsDestination.GENERAL) {
    destination = SettingsDestination.GENERAL
  }

  ZeroStudioTheme {
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("Settings") },
          actions = {
            IconButton(onClick = { destination = SettingsDestination.GENERAL }) {
              Icon(Icons.Outlined.Tune, contentDescription = "General settings")
            }
            IconButton(onClick = { destination = SettingsDestination.ABOUT }) {
              Icon(Icons.Outlined.Info, contentDescription = "About ZeroStudio")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
          )
        )
      },
      modifier = modifier.fillMaxSize()
    ) { innerPadding ->
      val contentModifier = Modifier.fillMaxSize().padding(innerPadding)
      if (foldingInfo.createsTwoRegions) {
        HingeAwareTwoPane(
          foldingInfo = foldingInfo,
          modifier = contentModifier,
          first = {
            SettingsNavigation(
              selected = destination,
              onSelected = { destination = it },
              horizontal = foldingInfo.isHorizontalHinge && foldingInfo.isHalfOpened,
              modifier = Modifier.fillMaxSize()
            )
          },
          second = {
            SettingsDestinationContent(
              destination = destination,
              activity = activity,
              containerId = containerId,
              modifier = Modifier.fillMaxSize()
            )
          }
        )
      } else {
        Row(contentModifier) {
          NavigationRail {
            SettingsDestination.entries.filter { it != SettingsDestination.ABOUT }.forEach { item ->
              NavigationRailItem(
                selected = destination == item,
                onClick = { destination = item },
                icon = {},
                label = { Text(item.label) }
              )
            }
          }
          VerticalDivider()
          SettingsDestinationContent(
            destination = destination,
            activity = activity,
            containerId = containerId,
            modifier = Modifier.weight(1f).fillMaxHeight()
          )
        }
      }
    }
  }
}

@Composable
private fun SettingsNavigation(
  selected: SettingsDestination,
  onSelected: (SettingsDestination) -> Unit,
  horizontal: Boolean,
  modifier: Modifier = Modifier,
) {
  val destinations = remember {
    SettingsDestination.entries.filter { it != SettingsDestination.ABOUT }
  }
  Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
    if (horizontal) {
      // In tabletop posture the upper physical display is the navigation region.
      // Keep the controls in one compact, horizontally scrollable strip rather than
      // rendering a vertical list that consumes the short upper display.
      Row(
        modifier = Modifier.fillMaxSize()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
      ) {
        destinations.forEach { item ->
          FilterChip(
            selected = selected == item,
            onClick = { onSelected(item) },
            label = { Text(item.label) }
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        item {
          Text(
            "Settings",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
          )
        }
        items(destinations) { item ->
          val isSelected = selected == item
          Surface(
            color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
              .clickable { onSelected(item) }
          ) {
            Text(
              item.label,
              color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                      else MaterialTheme.colorScheme.onSurface,
              style = MaterialTheme.typography.bodyLarge,
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsDestinationContent(
  destination: SettingsDestination,
  activity: FragmentActivity?,
  containerId: Int,
  modifier: Modifier = Modifier,
) {
  when (destination) {
    SettingsDestination.GENERAL -> GeneralSettingsScreen(
      onBack = {},
      modifier = modifier
    )
    SettingsDestination.EDITOR -> EditorSettingsScreen(
      onBack = {},
      modifier = modifier
    )
    SettingsDestination.PROJECT -> ProjectSettingsScreen(modifier = modifier)
    SettingsDestination.BUILD_RUN -> BuildRunSettingsScreen(modifier = modifier)
    SettingsDestination.DEVELOPER -> DeveloperSettingsScreen(modifier = modifier)
    SettingsDestination.SDK_MANAGER -> SdkManagerSettingsScreen(modifier = modifier)
    SettingsDestination.PRIVACY -> PrivacySettingsScreen(modifier = modifier)
    SettingsDestination.ABOUT -> AboutScreen(
      onBack = {},
      modifier = modifier
    )
    else -> Column(modifier = modifier) {
      Text(
        destination.label,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
      )
      Text(
        "This category has not yet been migrated. The legacy Preference Fragment remains available below with the existing preference groups and stored keys; this compatibility host is intentionally retained during migration.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
      )
      LegacySettingsHost(
        activity = activity,
        containerId = containerId,
        destination = destination,
        modifier = Modifier.weight(1f).fillMaxWidth()
      )
    }
  }
}

@Composable
private fun LegacySettingsHost(
  activity: FragmentActivity?,
  containerId: Int,
  destination: SettingsDestination,
  modifier: Modifier,
) {
  if (activity == null) {
    Text("Settings host requires FragmentActivity.")
    return
  }

  AndroidView(
    modifier = modifier.graphicsLayer { alpha = 1f },
    factory = { viewContext ->
      FragmentContainerView(viewContext).apply { id = containerId }
    },
    update = { container ->
      val fragmentManager = activity.supportFragmentManager
      val tag = LEGACY_SETTINGS_TAG_PREFIX + destination.name
      if (fragmentManager.findFragmentByTag(tag) == null && !fragmentManager.isStateSaved) {
        val selectedPreference: IPreference = when (destination) {
          SettingsDestination.PROJECT -> ProjectSettingPreferencesScreen()
          else -> return@AndroidView
        }
        fragmentManager.commit {
          setReorderingAllowed(true)
          fragmentManager.fragments
            .filter { it.tag?.startsWith(LEGACY_SETTINGS_TAG_PREFIX) == true }
            .forEach { remove(it) }
          val fragment = IDEPreferencesFragment().apply {
            arguments = Bundle().apply {
              putParcelableArrayList(
                IDEPreferencesFragment.EXTRA_CHILDREN,
                arrayListOf(selectedPreference)
              )
            }
          }
          add(container.id, fragment, tag)
        }
      }
    }
  )
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
  is FragmentActivity -> this
  is ContextWrapper -> baseContext.findFragmentActivity()
  else -> null
}

private const val LEGACY_SETTINGS_TAG_PREFIX = "zerostudio:legacy-settings:"
