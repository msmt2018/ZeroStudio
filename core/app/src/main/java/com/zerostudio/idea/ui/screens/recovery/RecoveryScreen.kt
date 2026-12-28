/*
 * Explicit recovery destination for an invalid or interrupted installation.
 */
package com.zerostudio.idea.ui.screens.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun RecoveryScreen(
  message: String,
  onResumeOnboarding: () -> Unit
) {
  Column(
    modifier = Modifier.fillMaxSize().padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    Text("ZeroStudio 需要恢复", style = MaterialTheme.typography.titleLarge)
    Text(message, style = MaterialTheme.typography.bodyMedium)
    Button(onClick = onResumeOnboarding) {
      Text("重新执行环境修复流程")
    }
  }
}
