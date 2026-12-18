/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.preferences.internal.EditorPreferences

/**
 * Compose implementation of the frequently used editor settings. It writes through the existing
 * EditorPreferences facade, preserving the persisted preference keys and runtime listeners.
 * The legacy preference screen remains available for editor options not migrated here yet.
 */
@Composable
fun EditorSettingsScreen(
  modifier: Modifier = Modifier,
  onBack: () -> Unit,
) {
  var fontSize by remember { mutableFloatStateOf(EditorPreferences.fontSize) }
  var tabSize by remember { mutableStateOf(EditorPreferences.tabSize) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    item {
      TextButton(onClick = onBack) { Text("Back to Settings") }
      Text("Editor", style = MaterialTheme.typography.headlineMedium)
      Text("Typography and indentation", style = MaterialTheme.typography.titleMedium)
    }
    item {
      OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
          Text("Font size: ${fontSize.toInt()} sp")
          Slider(
            value = fontSize.coerceIn(6f, 32f),
            onValueChange = { fontSize = it },
            onValueChangeFinished = { EditorPreferences.fontSize = fontSize },
            valueRange = 6f..32f,
            steps = 25,
          )
        }
      }
    }
    item {
      EditorChoiceRow(
        title = "Tab size",
        value = tabSize.toString(),
        choices = listOf(2, 4, 6, 8).map(Int::toString),
        onSelected = {
          tabSize = it.toInt()
          EditorPreferences.tabSize = tabSize
        },
      )
    }
    item { Text("Editing behavior", style = MaterialTheme.typography.titleMedium) }
    item { EditorSwitchRow("Auto-complete while typing", EditorPreferences.autoCompleteOnType) { EditorPreferences.autoCompleteOnType = it } }
    item { EditorSwitchRow("Use soft tabs", EditorPreferences.useSoftTab) { EditorPreferences.useSoftTab = it } }
    item { EditorSwitchRow("Word wrap", EditorPreferences.wordwrap) { EditorPreferences.wordwrap = it } }
    item { EditorSwitchRow("Smooth cursor movement", EditorPreferences.smoothCursorMovement) { EditorPreferences.smoothCursorMovement = it } }
    item { EditorSwitchRow("Auto-save", EditorPreferences.autoSaveEnabled) { EditorPreferences.autoSaveEnabled = it } }
    item { EditorSwitchRow("Save on focus loss", EditorPreferences.autoSaveOnFocusLoss) { EditorPreferences.autoSaveOnFocusLoss = it } }
    item { EditorSwitchRow("Save before build", EditorPreferences.autoSaveBeforeBuild) { EditorPreferences.autoSaveBeforeBuild = it } }
    item { EditorSwitchRow("Delete empty lines", EditorPreferences.deleteEmptyLines) { EditorPreferences.deleteEmptyLines = it } }
    item { EditorSwitchRow("Delete tabs on backspace", EditorPreferences.deleteTabsOnBackspace) { EditorPreferences.deleteTabsOnBackspace = it } }
    item { EditorSwitchRow("Sticky scroll", EditorPreferences.stickyScrollEnabled) { EditorPreferences.stickyScrollEnabled = it } }
    item { EditorSwitchRow("Pin line numbers", EditorPreferences.pinLineNumbers) { EditorPreferences.pinLineNumbers = it } }
    item { EditorSwitchRow("Font ligatures", EditorPreferences.fontLigatures) { EditorPreferences.fontLigatures = it } }
    item { EditorSwitchRow("Use custom font", EditorPreferences.useCustomFont) { EditorPreferences.useCustomFont = it } }
    item { EditorSwitchRow("Show visible password characters", EditorPreferences.visiblePasswordFlag) { EditorPreferences.visiblePasswordFlag = it } }
    item { EditorSwitchRow("Use ICU text handling", EditorPreferences.useIcu) { EditorPreferences.useIcu = it } }
    item { EditorSwitchRow("Use magnifier", EditorPreferences.useMagnifier) { EditorPreferences.useMagnifier = it } }
    item { EditorSwitchRow("Match completion case-insensitively", EditorPreferences.completionsMatchLower) { EditorPreferences.completionsMatchLower = it } }
  }
}

@Composable
private fun EditorSwitchRow(
  title: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  var current by remember(title) { mutableStateOf(checked) }
  OutlinedCard(Modifier.fillMaxWidth()) {
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
      Switch(
        checked = current,
        onCheckedChange = {
          current = it
          onCheckedChange(it)
        },
      )
    }
  }
}

@Composable
private fun EditorChoiceRow(
  title: String,
  value: String,
  choices: List<String>,
  onSelected: (String) -> Unit,
) {
  androidx.compose.material3.ExposedDropdownMenuBox(
    expanded = false,
    onExpandedChange = {},
  ) {
    OutlinedCard(Modifier.fillMaxWidth()) {
      Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(title)
        TextButton(onClick = { onSelected(if (value == "2") "4" else if (value == "4") "6" else if (value == "6") "8" else "2") }) {
          Text(value)
        }
      }
    }
  }
}
