/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.common.compose.adaptive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

data class ZeroStudioNavigationItem(
  val key: String,
  val label: String,
  val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZeroStudioAdaptiveNavigationScaffold(
  title: String,
  items: List<ZeroStudioNavigationItem>,
  selectedKey: String,
  onSelected: (String) -> Unit,
  modifier: Modifier = Modifier,
  navigationHeader: (@Composable () -> Unit)? = null,
  navigationIcon: @Composable () -> Unit = {},
  actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
  content: @Composable (PaddingValues) -> Unit
) {
  val windowClass = rememberZeroStudioWindowClass()
  val foldable = rememberZeroStudioFoldableInfo()
  val useFoldAwareNavigation = foldable.isSeparating &&
    (windowClass != ZeroStudioWindowClass.COMPACT || foldable.orientation == ZeroStudioFoldOrientation.HORIZONTAL)

  if (useFoldAwareNavigation) {
    ZeroStudioFoldAwareTwoPaneLayout(
      modifier = modifier.fillMaxSize(),
      master = {
        if (foldable.orientation == ZeroStudioFoldOrientation.VERTICAL) {
          PermanentDrawerSheet(
            modifier = Modifier.fillMaxHeight(),
            drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
              navigationHeader?.invoke()
              items.forEach { item ->
                NavigationDrawerItem(
                  selected = selectedKey == item.key,
                  onClick = { onSelected(item.key) },
                  icon = { Icon(item.icon, contentDescription = null) },
                  label = { Text(item.label) }
                )
              }
            }
          }
        } else {
          NavigationBar {
            items.take(5).forEach { item ->
              NavigationBarItem(
                selected = selectedKey == item.key,
                onClick = { onSelected(item.key) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(item.label, maxLines = 1) }
              )
            }
          }
        }
      },
      detail = {
        Scaffold(
          topBar = { TopAppBar(title = { Text(title) }, navigationIcon = navigationIcon, actions = actions) },
          content = content
        )
      }
    )
  } else {
    when (windowClass) {
      ZeroStudioWindowClass.COMPACT -> {
        Scaffold(
          modifier = modifier.fillMaxSize(),
          topBar = {
            TopAppBar(title = { Text(title) }, navigationIcon = navigationIcon, actions = actions)
          },
          bottomBar = {
            NavigationBar {
              items.take(5).forEach { item ->
                NavigationBarItem(
                  selected = selectedKey == item.key,
                  onClick = { onSelected(item.key) },
                  icon = { Icon(item.icon, contentDescription = null) },
                  label = { Text(item.label, maxLines = 1) }
                )
              }
            }
          },
          content = content
        )
      }
      ZeroStudioWindowClass.MEDIUM -> {
        Row(modifier = modifier.fillMaxSize()) {
          NavigationRail(
            modifier = Modifier.fillMaxHeight(),
            header = { navigationHeader?.invoke() }
          ) {
            items.forEach { item ->
              NavigationRailItem(
                selected = selectedKey == item.key,
                onClick = { onSelected(item.key) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(item.label, maxLines = 1) },
                alwaysShowLabel = true
              )
            }
          }
          Scaffold(
            modifier = Modifier.weight(1f),
            topBar = { TopAppBar(title = { Text(title) }, navigationIcon = navigationIcon, actions = actions) },
            content = content
          )
        }
      }
      ZeroStudioWindowClass.EXPANDED -> {
        PermanentNavigationDrawer(
          modifier = modifier.fillMaxSize(),
          drawerContent = {
            PermanentDrawerSheet(
              modifier = Modifier.fillMaxHeight(),
              drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                navigationHeader?.invoke()
                items.forEach { item ->
                  NavigationDrawerItem(
                    selected = selectedKey == item.key,
                    onClick = { onSelected(item.key) },
                    icon = { Icon(item.icon, contentDescription = null) },
                    label = { Text(item.label) }
                  )
                }
              }
            }
          }
        ) {
          Scaffold(
            topBar = { TopAppBar(title = { Text(title) }, navigationIcon = navigationIcon, actions = actions) },
            content = content
          )
        }
      }
    }
  }
}
