/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.preferences.internal.BuildPreferences

/** Compose front-end for the existing BuildPreferences keys; legacy preference storage is retained. */
@Composable
fun BuildRunSettingsScreen(modifier: Modifier = Modifier) {
  var gradlePath by remember { mutableStateOf(BuildPreferences.gradleInstallationDir) }
  var stacktrace by remember { mutableStateOf(BuildPreferences.isStacktraceEnabled) }
  var info by remember { mutableStateOf(BuildPreferences.isInfoEnabled) }
  var debug by remember { mutableStateOf(BuildPreferences.isDebugEnabled) }
  var scan by remember { mutableStateOf(BuildPreferences.isScanEnabled) }
  var warningMode by remember { mutableStateOf(BuildPreferences.isWarningModeAllEnabled) }
  var buildCache by remember { mutableStateOf(BuildPreferences.isBuildCacheEnabled) }
  var offline by remember { mutableStateOf(BuildPreferences.isOfflineEnabled) }
  var launchAfterInstall by remember { mutableStateOf(BuildPreferences.launchAppAfterInstall) }
  var clearLogcat by remember { mutableStateOf(BuildPreferences.clearLogcatBeforeRun) }

  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    Text("Gradle", style = MaterialTheme.typography.titleLarge)
    Text("Custom Gradle installation", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
      value = gradlePath,
      onValueChange = { gradlePath = it; BuildPreferences.gradleInstallationDir = it },
      modifier = Modifier.fillMaxWidth(),
      label = { Text("Gradle installation directory") },
      supportingText = { Text("Leave empty to use the configured/default Gradle distribution.") },
      singleLine = true
    )
    Text("Command-line options", style = MaterialTheme.typography.titleMedium)
    SettingSwitch("--stacktrace", "Print stack traces for build failures.", stacktrace) {
      stacktrace = it; BuildPreferences.isStacktraceEnabled = it
    }
    SettingSwitch("--info", "Enable informational build logging.", info) {
      info = it; BuildPreferences.isInfoEnabled = it
    }
    SettingSwitch("--debug", "Enable debug-level build logging.", debug) {
      debug = it; BuildPreferences.isDebugEnabled = it
    }
    SettingSwitch("--scan", "Publish a Gradle Build Scan when supported.", scan) {
      scan = it; BuildPreferences.isScanEnabled = it
    }
    SettingSwitch("--warning-mode all", "Show all Gradle deprecation warnings.", warningMode) {
      warningMode = it; BuildPreferences.isWarningModeAllEnabled = it
    }
    SettingSwitch("--build-cache", "Reuse cached task outputs.", buildCache) {
      buildCache = it; BuildPreferences.isBuildCacheEnabled = it
    }
    SettingSwitch("--offline", "Run builds without resolving remote dependencies.", offline) {
      offline = it; BuildPreferences.isOfflineEnabled = it
    }
    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
    Text("Run options", style = MaterialTheme.typography.titleLarge)
    SettingSwitch("Launch app after install", "Automatically launch the installed application after a successful build.", launchAfterInstall) {
      launchAfterInstall = it; BuildPreferences.launchAppAfterInstall = it
    }
    SettingSwitch("Clear Logcat before run", "Clear existing Logcat output before launching the app.", clearLogcat) {
      clearLogcat = it; BuildPreferences.clearLogcatBeforeRun = it
    }
    Text(
      "The installed JDK selector and destructive Gradle cache action remain in the legacy compatibility screen until their runtime flows are migrated.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}

@Composable
private fun SettingSwitch(
  title: String,
  summary: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.bodyLarge)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
