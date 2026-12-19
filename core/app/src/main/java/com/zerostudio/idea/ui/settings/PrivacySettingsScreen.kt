/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.stats.AndroidIDEStats

/** Read-only disclosure of the exact anonymous diagnostic fields used by the legacy statistics screen. */
@Composable
fun PrivacySettingsScreen(modifier: Modifier = Modifier) {
  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text("Diagnostic data", style = MaterialTheme.typography.titleLarge)
    Text(
      "The existing statistics screen exposes the following device and application metadata. " +
        "Values are read from the same AndroidIDEStats provider used by the legacy preferences.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    HorizontalDivider()
    PrivacyValue("Device identifier", AndroidIDEStats.uniqueDeviceId)
    PrivacyValue("Device model", AndroidIDEStats.deviceModel)
    PrivacyValue("Android version", AndroidIDEStats.androidVersion.toString())
    PrivacyValue("Application version", AndroidIDEStats.appVersion)
    PrivacyValue("CPU architecture", AndroidIDEStats.cpuArch)
    PrivacyValue("Country", AndroidIDEStats.country)
  }
}

@Composable
private fun PrivacyValue(label: String, value: String) {
  Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Text(label, style = MaterialTheme.typography.titleSmall)
    Text(
      value.ifBlank { "Unavailable" },
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}
