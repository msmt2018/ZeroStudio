/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import com.zerostudio.idea.preferences.internal.GeneralPreferences

/**
 * Controls ZeroStudio's own progress-driven in-app back transitions.
 *
 * It deliberately does not control Android's system predictive-back animations.
 */
@Composable
fun PredictiveBackPreference(modifier: Modifier = Modifier) {
  var enabled by remember { mutableStateOf(GeneralPreferences.predictiveBackEnabled) }

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Text("预测性返回动画", style = MaterialTheme.typography.titleMedium)
        Text(
          text = if (enabled) {
            "启用应用内返回手势进度动画。返回手势取消时，页面会恢复原位。"
          } else {
            "关闭 ZeroStudio 自定义进度动画；系统返回手势和系统级返回动画仍可使用。"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
          text = if (Build.VERSION.SDK_INT >= 35) {
            "Android 15 及以上：系统返回动画由 Android 管理。"
          } else {
            "Android 13/14：系统级动画还受系统开发者选项控制。"
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      Switch(
        checked = enabled,
        onCheckedChange = { value ->
          GeneralPreferences.predictiveBackEnabled = value
          enabled = value
        }
      )
    }
  }
}
