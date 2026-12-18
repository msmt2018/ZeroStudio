package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent

@Composable
internal fun OnboardingPermissionsScreen(
    hazeState: HazeState,
    permissions: List<OnboardingPermission>,
    onRequestPermission: (String) -> Unit,
) {
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 720.dp) {
        Column(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("授予必要权限", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "这些权限用于项目文件访问、构建产物安装和后台任务通知。每项权限均可单独管理。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(permissions, key = { it.key }) { permission ->
                    PermissionCard(permission, onRequestPermission)
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(permission: OnboardingPermission, onRequestPermission: (String) -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (permission.key) {
                    "notifications" -> Icons.Rounded.Notifications
                    "storage" -> Icons.Rounded.Storage
                    else -> Icons.Rounded.Lock
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(permission.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(permission.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (permission.granted) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "已授权", tint = MaterialTheme.colorScheme.primary)
            } else {
                Button(onClick = { onRequestPermission(permission.key) }) { Text("授权") }
            }
        }
    }
}
