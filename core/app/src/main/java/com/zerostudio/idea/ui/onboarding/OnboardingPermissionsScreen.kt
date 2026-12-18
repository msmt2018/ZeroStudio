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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NotificationsActive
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
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent
import dev.chrisbanes.haze.HazeState

@Composable
internal fun OnboardingPermissionsScreen(
    hazeState: HazeState,
    permissions: List<OnboardingPermission>,
    onRequestPermission: (String) -> Unit,
    onRequestAll: () -> Unit,
) {
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 720.dp) {
        Column(Modifier.fillMaxSize().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("权限申请", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "ZeroStudio 需要以下系统权限以完成本地构建、APK 安装与文件管理。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("授权进度", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("${permissions.count { it.granted }} / ${permissions.size}", color = MaterialTheme.colorScheme.primary)
                    }
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { if (permissions.isEmpty()) 0f else permissions.count { it.granted }.toFloat() / permissions.size },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = onRequestAll, enabled = permissions.any { !it.granted }, modifier = Modifier.fillMaxWidth()) {
                        Text("一键申请")
                    }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when (permission.key) {
                    "notifications" -> Icons.Rounded.NotificationsActive
                    "storage" -> Icons.Rounded.Storage
                    "all_files" -> Icons.Rounded.FolderOpen
                    else -> Icons.Rounded.InstallMobile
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
                Button(onClick = { onRequestPermission(permission.key) }) { Text("去授权") }
            }
        }
    }
}
