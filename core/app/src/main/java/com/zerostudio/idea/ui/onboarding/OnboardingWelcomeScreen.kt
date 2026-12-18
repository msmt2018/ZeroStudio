package com.zerostudio.idea.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioCenteredContent
import com.zerostudio.idea.ui.compose.glass.ZeroStudioGlassSurface

@Composable
internal fun OnboardingWelcomeScreen(hazeState: HazeState) {
    ZeroStudioCenteredContent(Modifier.fillMaxSize().padding(horizontal = 24.dp), maxWidth = 620.dp) {
        Column(
            Modifier.fillMaxSize().padding(top = 18.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(240.dp).background(
                        Brush.radialGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), Color.Transparent)),
                        CircleShape,
                    ),
                )
                Surface(
                    Modifier.size(156.dp).shadow(28.dp, CircleShape),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Code, null, Modifier.size(78.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Icon(Icons.Rounded.Terminal, null, Modifier.align(Alignment.BottomEnd).padding(end = 18.dp).size(44.dp), tint = MaterialTheme.colorScheme.tertiary)
                Icon(Icons.Rounded.DeveloperMode, null, Modifier.align(Alignment.TopStart).padding(start = 18.dp).size(36.dp), tint = MaterialTheme.colorScheme.secondary)
            }
            Spacer(Modifier.height(34.dp))
            Text("构建你的开发工作台", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                "从源码编辑、终端环境到 Android 工具链，ZeroStudio 将移动端开发所需的工作流整合在一个工作空间。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(26.dp))
            ZeroStudioGlassSurface(hazeState, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    FeatureLine("源码与工程", "编辑、管理和构建 Android 项目")
                    FeatureLine("Linux 终端", "通过独立 RootFS 提供命令行环境")
                    FeatureLine("开发工具链", "配置 JDK、Android SDK 与构建组件")
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("让开发环境在设备上就绪。", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun FeatureLine(title: String, summary: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
