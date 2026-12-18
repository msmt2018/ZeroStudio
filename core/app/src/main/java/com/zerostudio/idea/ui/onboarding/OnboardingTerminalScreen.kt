package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent
import dev.chrisbanes.haze.HazeState

@Composable
internal fun OnboardingTerminalScreen(
    hazeState: HazeState,
    ready: Boolean,
    busy: Boolean,
    onInitialize: () -> Unit,
) {
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 720.dp) {
        Column(Modifier.fillMaxSize().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("终端初始化", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "创建 Terminal 会话并准备 Zsh / PTY。会话、RootFS、Shell 环境变量和挂载均由 terminal:app 提供。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Terminal Runtime", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    StatusLine("Linux RootFS", ready, if (ready) "已检测到可用 RootFS" else "需要先在 Terminal 中选择并安装 Linux RootFS")
                    StatusLine("Zsh / PTY", ready, if (ready) "等待创建交互式终端会话" else "RootFS 安装后自动准备")
                    StatusLine("共享环境挂载", ready, if (ready) "/opt/zerostudio 已准备" else "将在 RootFS 初始化时挂载")
                    Button(onClick = onInitialize, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        if (busy) CircularProgressIndicator(strokeWidth = 2.dp)
                        Text(if (ready) "创建终端会话并初始化" else "打开 Terminal 安装 Linux RootFS", Modifier.padding(start = 8.dp))
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("终端启动日志", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text("zerostudio@android:~$ init-env", style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Text(if (ready) "[00:01] RootFS detected · ready to create PTY" else "[pending] Waiting for a Linux RootFS", style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StatusLine(title: String, ready: Boolean, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (ready) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
        else Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
