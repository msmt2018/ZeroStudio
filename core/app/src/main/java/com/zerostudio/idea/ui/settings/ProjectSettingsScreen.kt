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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.preferences.internal.ProjectsPreferences

/**
 * Compose migration of the project-template preferences.
 *
 * Existing ProjectsPreferences properties are deliberately used so the legacy preference keys
 * remain the single source of truth while old Preference Fragment callers are still supported.
 */
@Composable
fun ProjectSettingsScreen(modifier: Modifier = Modifier) {
  var projectName by remember { mutableStateOf(ProjectsPreferences.defaultProjectName) }
  var packageName by remember { mutableStateOf(ProjectsPreferences.defaultPackageName) }
  var spanCount by remember { mutableIntStateOf(ProjectsPreferences.templateListSpanCount.coerceIn(1, 4)) }

  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp)
  ) {
    Text("Project templates", style = MaterialTheme.typography.titleLarge)
    Text(
      "Default values used when creating a new project.",
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    OutlinedTextField(
      value = projectName,
      onValueChange = {
        projectName = it
        ProjectsPreferences.defaultProjectName = it.trim().ifEmpty { "My Application" }
      },
      modifier = Modifier.fillMaxWidth(),
      label = { Text("Default project name") },
      singleLine = true
    )
    OutlinedTextField(
      value = packageName,
      onValueChange = {
        packageName = it
        ProjectsPreferences.defaultPackageName =
          it.trim().ifEmpty { "com.example.myapplication" }
      },
      modifier = Modifier.fillMaxWidth(),
      label = { Text("Default package name") },
      supportingText = { Text("Example: com.example.myapplication") },
      singleLine = true
    )
    Text("Template list layout", style = MaterialTheme.typography.titleMedium)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
      (1..4).forEach { count ->
        SegmentedButton(
          selected = spanCount == count,
          onClick = {
            spanCount = count
            ProjectsPreferences.templateListSpanCount = count
          },
          shape = SegmentedButtonDefaults.itemShape(index = count - 1, count = 4)
        ) {
          Text(if (count == 1) "List" else "$count columns")
        }
      }
    }
  }
}
