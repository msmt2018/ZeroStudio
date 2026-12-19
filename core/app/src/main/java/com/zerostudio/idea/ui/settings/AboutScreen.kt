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
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val PROJECT_URL = "https://github.com/msmt2018/ZeroStudio"
private const val CONTRIBUTOR_URL = "$PROJECT_URL/blob/main/CONTRIBUTING.md"
private const val EMAIL_ADDRESS = "zerostudio@outlook.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
  onBack: () -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val versionName = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
  }.getOrNull().orEmpty().ifBlank { "Development build" }

  Scaffold(
    modifier = modifier,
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
          AboutActionRow(Icons.Outlined.Groups, "贡献者与社区", "查看项目贡献方式") {
            openExternal(context, CONTRIBUTOR_URL)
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
            openExternal(context, CONTRIBUTOR_URL)
          }
          AboutDivider()
          AboutActionRow(Icons.Outlined.Policy, "开源许可证", "GPL-3.0-or-later") {
            openExternal(context, "$PROJECT_URL/blob/main/LICENSE")
          }
          AboutDivider()
          AboutActionRow(Icons.Outlined.Favorite, "赞助项目", "支持 ZeroStudio 持续开发") {
            openExternal(context, "https://github.com/sponsors/msmt2018")
          }
        }
      }
    }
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
