/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.activities.SdkManagerActivity

/**
 * Compose-native settings destination. The SDK manager remains its established Activity because
 * that screen owns download/install orchestration; this destination provides the native entry
 * point without duplicating or bypassing that runtime.
 */
@Composable
fun SdkManagerSettingsScreen(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  Column(
    modifier = modifier.fillMaxSize().padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text("Android SDK", style = MaterialTheme.typography.titleLarge)
    Text(
      "Manage Android SDK platforms, build-tools, platform-tools, NDK and CMake using the " +
        "existing SDK installation workflow.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Button(onClick = {
      context.startActivity(Intent(context, SdkManagerActivity::class.java))
    }) {
      Icon(Icons.Outlined.Android, contentDescription = null)
      Text("Open SDK Manager", modifier = Modifier.padding(start = 8.dp))
    }
  }
}
