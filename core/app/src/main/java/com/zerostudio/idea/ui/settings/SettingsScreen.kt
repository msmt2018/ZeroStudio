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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commit
import androidx.fragment.app.FragmentContainerView
import com.zerostudio.idea.common.ui.adaptive.AdaptiveWindowLayout
import com.zerostudio.idea.common.ui.theme.ZeroStudioTheme
import com.zerostudio.idea.fragments.IDEPreferencesFragment
import com.zerostudio.idea.preferences.IDEPreferences as preferenceRoot
import com.zerostudio.idea.preferences.IPreference
import com.zerostudio.idea.preferences.addRootPreferences
import com.zerostudio.idea.ui.adaptive.rememberWindowFoldingInfo

private enum class SettingsDestination { HOME, GENERAL, EDITOR, ABOUT }

/**
 * Compose-owned Settings navigation. WindowManager folding features are observed live so a
 * separating hinge is not confused with a width-only breakpoint. Legacy preferences remain
 * temporarily hosted until each group has a native Compose implementation.
 */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
  val activity = LocalContext.current.findFragmentActivity()
  val foldingInfo = rememberWindowFoldingInfo(activity)
  var destination by remember { mutableStateOf(SettingsDestination.HOME) }
  val containerId = remember { View.generateViewId() }

  BackHandler(enabled = destination != SettingsDestination.HOME) {
    destination = SettingsDestination.HOME
  }

  ZeroStudioTheme {
    Box(modifier = modifier.fillMaxSize()) {
      Scaffold(
        topBar = {
          TopAppBar(
            title = { Text("设置") },
            actions = {
              IconButton(onClick = { destination = SettingsDestination.GENERAL }) {
                Icon(Icons.Outlined.Tune, contentDescription = "常规设置")
              }
              TextButton(onClick = { destination = SettingsDestination.EDITOR }) {
                Text("Editor")
              }
              IconButton(onClick = { destination = SettingsDestination.ABOUT }) {
                Icon(Icons.Outlined.Info, contentDescription = "关于 ZeroStudio")
              }
            },
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surface
            )
          )
        }
      ) { innerPadding ->
        AdaptiveWindowLayout(
          modifier = Modifier.fillMaxSize().padding(innerPadding),
          hasSeparatingHinge = foldingInfo.createsTwoRegions,
          compact = { _ ->
            LegacySettingsHost(
              activity = activity,
              containerId = containerId,
              destination = destination,
              modifier = Modifier.fillMaxSize()
            )
          },
          medium = { _ ->
            LegacySettingsHost(
              activity = activity,
              containerId = containerId,
              destination = destination,
              modifier = Modifier.fillMaxSize()
            )
          },
          expanded = { _ ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
              LegacySettingsHost(
                activity = activity,
                containerId = containerId,
                destination = destination,
                modifier = Modifier.fillMaxWidth().fillMaxHeight().widthIn(max = 960.dp)
              )
            }
          }
        )
      }

      if (destination == SettingsDestination.GENERAL) {
        GeneralSettingsScreen(
          onBack = { destination = SettingsDestination.HOME },
          modifier = Modifier.fillMaxSize()
        )
      }

      if (destination == SettingsDestination.EDITOR) {
        EditorSettingsScreen(
          onBack = { destination = SettingsDestination.HOME },
          modifier = Modifier.fillMaxSize()
        )
      }

      if (destination == SettingsDestination.ABOUT) {
        AboutScreen(
          onBack = { destination = SettingsDestination.HOME },
          modifier = Modifier.fillMaxSize()
        )
      }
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
    modifier = modifier.graphicsLayer {
      alpha = if (destination == SettingsDestination.HOME) 1f else 0f
    },
    factory = { viewContext ->
      FragmentContainerView(viewContext).apply { id = containerId }
    },
    update = { container ->
      val fragmentManager = activity.supportFragmentManager
      if (fragmentManager.findFragmentByTag(LEGACY_SETTINGS_TAG) == null) {
        val children = synchronized(preferenceRoot) {
          (preferenceRoot.children as? MutableList<IPreference>)?.clear()
          preferenceRoot.addRootPreferences()
          ArrayList(preferenceRoot.children)
        }
        val fragment = IDEPreferencesFragment().apply {
          arguments = Bundle().apply {
            putParcelableArrayList(IDEPreferencesFragment.EXTRA_CHILDREN, children)
          }
        }
        if (!fragmentManager.isStateSaved) {
          fragmentManager.commit {
            setReorderingAllowed(true)
            add(container.id, fragment, LEGACY_SETTINGS_TAG)
          }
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

private const val LEGACY_SETTINGS_TAG = "zerostudio:legacy-settings"
