package com.zerostudio.idea.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.state.ToggleableState
import com.zerostudio.idea.repository.sdkmanager.models.InstallStatus
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent
import dev.chrisbanes.haze.HazeState

@Composable
internal fun OnboardingToolchainScreen(
    hazeState: HazeState,
    sdkmanInstalled: Boolean,
    javaVersions: List<String>,
    sdkmanInstalling: Boolean,
    sdkmanError: String?,
    nodes: List<SdkTreeNode>,
    loading: Boolean,
    installRunning: Boolean,
    installProgress: Float,
    installLog: String,
    toolchainError: String?,
    selectedJdk: String,
    installGit: Boolean,
    installSsh: Boolean,
    onJdkChange: (String) -> Unit,
    onGitChange: (Boolean) -> Unit,
    onSshChange: (Boolean) -> Unit,
    onToggleNode: (SdkTreeNode) -> Unit,
    onExpandNode: (SdkTreeNode) -> Unit,
    onInstallToolchain: () -> Unit,
    onInstallSdkman: () -> Unit,
    onInstallJava: (String) -> Unit,
) {
    var versionsExpanded by remember { mutableStateOf(false) }
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 760.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SDK 与工具链", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "选择 Android SDK、Build-Tools、NDK 与 CMake 版本。JDK 将在终端运行时就绪后安装，避免在未初始化的终端环境中执行安装。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("JDK / OpenJDK", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("安装到 ZeroStudio 的 Termux 工具链目录，供 IDE 编译、Gradle Tooling API 与语言服务使用。SDKMAN 可额外管理 Linux RootFS 内的 Java 发行版。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            listOf("17", "21").forEach { version ->
                                Row(Modifier.weight(1f).clickable { onJdkChange(version) }, verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedJdk == version, onClick = { onJdkChange(version) })
                                    Text("JDK $version")
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = installGit, onCheckedChange = onGitChange)
                            Text("Git", Modifier.weight(1f))
                            Checkbox(checked = installSsh, onCheckedChange = onSshChange)
                            Text("OpenSSH")
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Android SDK 组件", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator()
                            Text("正在获取可用组件与版本清单…", Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (nodes.isEmpty()) {
                        Text("未能读取 SDK 组件清单。检查网络后可重试。", color = MaterialTheme.colorScheme.error)
                    } else {
                        nodes.forEach { node -> SdkNodeCard(node, onToggleNode, onExpandNode) }
                    }
                }
            }
            item {
                Button(
                    onClick = onInstallToolchain,
                    enabled = !installRunning && !loading && nodes.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (installRunning) CircularProgressIndicator(strokeWidth = 2.dp)
                    Text(if (installRunning) "正在安装工具链…" else "安装所选工具链", Modifier.padding(start = 8.dp))
                }
                if (toolchainError != null) Text(toolchainError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (installRunning) {
                    LinearProgressIndicator(progress = { installProgress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    if (installLog.isNotBlank()) Text(installLog, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Code, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text("SDKMAN! · Linux RootFS Java", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(if (sdkmanInstalled) "SDKMAN 已安装 · ${javaVersions.size} 个可用 Java 版本" else "安装到共享目录 /opt/zerostudio/sdkman", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (sdkmanInstalled) Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Button(onClick = onInstallSdkman, enabled = !sdkmanInstalling, modifier = Modifier.fillMaxWidth()) {
                            if (sdkmanInstalling) CircularProgressIndicator(strokeWidth = 2.dp)
                            Text(if (sdkmanInstalled) "重新获取 Java 版本" else "安装 SDKMAN", Modifier.padding(start = 8.dp))
                        }
                        if (sdkmanError != null) Text(sdkmanError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        if (sdkmanInstalled) {
                            Row(Modifier.fillMaxWidth().clickable { versionsExpanded = !versionsExpanded }, verticalAlignment = Alignment.CenterVertically) {
                                Text("可用 Java 版本", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                Text(javaVersions.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Icon(if (versionsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                            }
                            AnimatedVisibility(versionsExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    javaVersions.forEach { version ->
                                        Row(Modifier.fillMaxWidth().clickable { onInstallJava(version) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(version, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                            Text("安装", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SdkNodeCard(
    node: SdkTreeNode,
    onToggleNode: (SdkTreeNode) -> Unit,
    onExpandNode: (SdkTreeNode) -> Unit,
) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = node.checkedState == ToggleableState.On,
                    onCheckedChange = { onToggleNode(node) },
                )
                Text(node.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (node.isGroup) {
                    TextButton(onClick = { onExpandNode(node) }) {
                        Icon(if (node.isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                    }
                } else if (node.status == InstallStatus.INSTALLED) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            AnimatedVisibility(node.isGroup && node.isExpanded) {
                Column(Modifier.padding(start = 12.dp)) {
                    node.children.forEach { child ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = child.checkedState == ToggleableState.On,
                                onCheckedChange = { onToggleNode(child) },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(child.name, style = MaterialTheme.typography.bodyMedium)
                                if (child.status == InstallStatus.INSTALLED) Text("已安装", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
