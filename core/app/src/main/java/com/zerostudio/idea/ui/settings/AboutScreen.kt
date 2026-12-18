/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.widget.drawer.DrawerContainer
import com.zerostudio.idea.widget.drawer.config.DrawerConfig
import com.zerostudio.idea.widget.drawer.core.DrawerAnchorStrategies
import com.zerostudio.idea.widget.drawer.panel.drawerPanelContent

private const val PROJECT_URL = "https://github.com/msmt2018/ZeroStudio"
private const val CONTRIBUTOR_URL = "$PROJECT_URL/graphs/contributors"
private const val CONTRIBUTING_URL = "$PROJECT_URL/blob/main/CONTRIBUTING.md"
private const val SPONSOR_URL = "https://github.com/sponsors/msmt2018"
private const val EMAIL_ADDRESS = "zerostudio@outlook.com"

private enum class AboutDrawer { CONTRIBUTORS, SPONSORS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
  onBack: () -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  var activeDrawer by remember { mutableStateOf<AboutDrawer?>(null) }
  val drawerState = com.zerostudio.idea.widget.drawer.rememberDrawerContainerState()
  val versionName = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
  }.getOrNull().orEmpty().ifBlank { "Development build" }

  val drawerConfig = DrawerConfig(
    anchorStrategy = DrawerAnchorStrategies.contentBased(),
    expandedContent = drawerPanelContent {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (activeDrawer == AboutDrawer.CONTRIBUTORS) "贡献者与社区" else "赞助 ZeroStudio",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge
          )
          IconButton(onClick = { drawerState.collapse() }) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭抽屉")
          }
        }
        when (activeDrawer) {
          AboutDrawer.CONTRIBUTORS -> {
            Text(
              "感谢所有通过代码、问题反馈、文档、测试和社区支持参与 ZeroStudio 的贡献者。",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            DrawerAction("查看贡献者名单", "GitHub Contributors", Icons.Outlined.Groups) {
              openExternal(context, CONTRIBUTOR_URL)
            }
            DrawerAction("参与项目贡献", "贡献指南、开发流程与提交规范", Icons.Outlined.Code) {
              openExternal(context, CONTRIBUTING_URL)
            }
          }
          AboutDrawer.SPONSORS -> {
            Text(
              "赞助用于支持项目维护、基础设施和持续开发。赞助行为由 GitHub Sponsors 管理。",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            DrawerAction("打开赞助页面", "GitHub Sponsors · @msmt2018", Icons.Outlined.Favorite) {
              openExternal(context, SPONSOR_URL)
            }
          }
          null -> Unit
        }
      }
    }
  )

  DrawerContainer(
    modifier = modifier.fillMaxSize(),
    config = drawerConfig,
    state = drawerState,
    title = when (activeDrawer) {
      AboutDrawer.CONTRIBUTORS -> "贡献者与社区"
      AboutDrawer.SPONSORS -> "赞助 ZeroStudio"
      null -> null
    },
    content = {
      Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
          TopAppBar(
            title = { Text("关于 ZeroStudio") },
            navigationIcon = {
              IconButton(onClick = onBack) {
                Icon(Icons.Outlined.Terminal, contentDescription = "返回设置")
              }
            },
            colors = TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surface
            )
          )
        }
      ) { innerPadding ->
        Column(
          modifier = Modifier.fillMaxWidth().padding(innerPadding).padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(22.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(76.dp)
              ) {
                Icon(
                  Icons.Outlined.Code,
                  contentDescription = null,
                  modifier = Modifier.padding(19.dp),
                  tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
              }
              Text("ZeroStudio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
              Text("Android 开发环境与移动 IDE", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(
                "版本 $versionName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          AboutSectionTitle("社区与联系")
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
          ) {
            Column {
              AboutActionRow(Icons.Outlined.Language, "项目主页", PROJECT_URL) {
                openExternal(context, PROJECT_URL)
              }
              AboutDivider()
              AboutActionRow(Icons.Outlined.Email, "电子邮件", EMAIL_ADDRESS) {
                context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$EMAIL_ADDRESS")))
              }
              AboutDivider()
              AboutActionRow(Icons.Outlined.Groups, "贡献者与社区", "查看贡献者、参与方式和社区信息") {
                activeDrawer = AboutDrawer.CONTRIBUTORS
                drawerState.expand()
              }
            }
          }

          AboutSectionTitle("项目")
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
          ) {
            Column {
              AboutActionRow(Icons.Outlined.Code, "参与贡献", "源码、问题反馈与开发文档") {
                openExternal(context, CONTRIBUTING_URL)
              }
              AboutDivider()
              AboutActionRow(Icons.Outlined.Policy, "开源许可证", "GPL-3.0-or-later") {
                openExternal(context, "$PROJECT_URL/blob/main/LICENSE")
              }
              AboutDivider()
              AboutActionRow(Icons.Outlined.Favorite, "赞助项目", "支持 ZeroStudio 持续开发") {
                activeDrawer = AboutDrawer.SPONSORS
                drawerState.expand()
              }
            }
          }
        }
      }
    }
  )
}

@Composable
private fun DrawerAction(
  title: String,
  summary: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.Outlined.OpenInNew, contentDescription = "打开", tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun AboutSectionTitle(text: String) {
  Text(
    text,
    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    fontWeight = FontWeight.SemiBold
  )
}

@Composable
private fun AboutActionRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  summary: String,
  onClick: () -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.Outlined.OpenInNew, contentDescription = "打开", tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun AboutDivider() {
  androidx.compose.material3.HorizontalDivider(
    modifier = Modifier.padding(start = 54.dp),
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
  )
}

private fun openExternal(context: android.content.Context, url: String) {
  context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}
