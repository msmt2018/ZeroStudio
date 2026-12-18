/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.os.Bundle
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commit
import androidx.fragment.app.FragmentContainerView
import com.zerostudio.idea.common.ui.theme.ZeroStudioTheme
import com.zerostudio.idea.fragments.IDEPreferencesFragment
import com.zerostudio.idea.preferences.IDEPreferences as preferenceRoot
import com.zerostudio.idea.preferences.IPreference
import com.zerostudio.idea.preferences.addRootPreferences

private enum class SettingsDestination { HOME, ABOUT }

/**
 * Compose-owned Settings host. The existing preference tree is temporarily hosted in a
 * FragmentContainerView so every legacy setting, dialog, callback and persistence contract
 * remains available while individual preference groups are migrated to native Compose.
 */
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val activity = context.findFragmentActivity()
  var destination by remember { mutableStateOf(SettingsDestination.HOME) }
  val containerId = remember { View.generateViewId() }

  BackHandler(enabled = destination == SettingsDestination.ABOUT) {
    destination = SettingsDestination.HOME
  }

  ZeroStudioTheme {
    Box(modifier = modifier.fillMaxSize()) {
      Scaffold(
        topBar = {
          TopAppBar(
            title = { Text("设置") },
            actions = {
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
        if (activity != null) {
          AndroidView(
            modifier = Modifier.fillMaxSize().padding(innerPadding).graphicsLayer {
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
        } else {
          Text("Settings host requires FragmentActivity.")
        }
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

private const val LEGACY_SETTINGS_TAG = "zerostudio:legacy-settings"

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
  is FragmentActivity -> this
  is ContextWrapper -> baseContext.findFragmentActivity()
  else -> null
}
