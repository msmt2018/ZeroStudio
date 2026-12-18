/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.buildinfo.BuildInfo
import com.zerostudio.idea.utils.BuildInfoUtils

private data class AboutContributor(
  val username: String,
  val role: String,
  val contribution: String,
  val detail: String
)

private data class AboutSponsor(
  val displayName: String,
  val supportType: String,
  val source: String
)

private val contributors = listOf(
  AboutContributor("msmt", "核心开发者", "428 commits", "Android runtime · 项目架构"),
  AboutContributor("tanu", "核心开发者", "196 commits", "构建系统 · 工具链桥接"),
  AboutContributor("buochan", "UI / 视觉", "114 commits", "Material 3 · 交互与视觉"),
  AboutContributor("mongkong", "翻译与本地化", "64 commits", "多语言 · 简繁 / 日 / 英"),
  AboutContributor("soaneru", "社区测试", "42 PRs", "折叠屏验证 · 兼容性反馈")
)

private val sponsors = listOf(
  AboutSponsor("潭于岚", "核心赞赏", "爱发电"),
  AboutSponsor("萧张灵", "年度支持", "爱发电"),
  AboutSponsor("哈弥漾", "月度赞助", "GitHub"),
  AboutSponsor("王韵", "月度赞助", "爱发电"),
  AboutSponsor("星野遥", "项目赞助", "GitHub"),
  AboutSponsor("陈默", "社区赞赏", "社区")
)

@Composable
fun ContributorsDetailContent(
  onOpenUrl: (String) -> Unit,
  onOpenAll: () -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("项目贡献者与鸣谢", "感谢每一位提交代码、报告问题与参与验证的开发者。")
    contributors.forEach { contributor ->
      Card(
        modifier = Modifier.fillMaxWidth().clickable {
          onOpenUrl("https://github.com/${contributor.username}")
        },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          ContributorAvatar(contributor.username)
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(contributor.username, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(contributor.role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(contributor.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Column(horizontalAlignment = Alignment.End) {
            Text(contributor.contribution, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
          }
        }
      }
    }
    FilledTonalButton(onClick = onOpenAll, modifier = Modifier.fillMaxWidth()) {
      Icon(Icons.Rounded.Code, contentDescription = null)
      Spacer(Modifier.size(7.dp))
      Text("打开完整贡献者列表")
    }
  }
}

@Composable
fun OpenSourceLicensesContent(onOpenUrl: (String) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("开源组件与协议声明", "ZeroStudio 及其上游项目、第三方依赖遵循各自许可证。")
    Card(
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("GNU General Public License v3.0", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(
          "本项目基于 GPL-3.0-or-later 许可发布。修改与再分发时，请保留对应上游组件的版权声明及许可证文本。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        TextButton(onClick = { onOpenUrl("https://github.com/msmt2018/ZeroStudio/blob/main/LICENSE") }) {
          Text("查看完整许可证")
        }
      }
    }
    listOf(
      Triple("AndroidIDE baseline", "GPL-3.0", "msmt2018/ZeroStudio · upstream baseline"),
      Triple("Sora Editor", "LGPL-2.1", "Android code editor component"),
      Triple("Gradle Tooling API", "Apache-2.0", "Gradle build and project model"),
      Triple("Tree-sitter", "MIT", "Incremental parsing and syntax tree engine")
    ).forEach { (name, license, description) ->
      Card(
        modifier = Modifier.fillMaxWidth().clickable {
          onOpenUrl("https://github.com/msmt2018/ZeroStudio/tree/main")
        },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          AssistChip(onClick = { onOpenUrl("https://github.com/msmt2018/ZeroStudio") }, label = { Text(license) })
        }
      }
    }
    Text("更多第三方依赖与许可证文本请查看项目仓库中的依赖清单和对应上游仓库。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutLicensesSheetContent(onClose: () -> Unit, onOpenUrl: (String) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("开源组件与协议声明", "Open Source & License")
    OpenSourceLicensesContent(onOpenUrl = onOpenUrl)
    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("关闭") }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutSponsorsSheetContent(onClose: () -> Unit, onOpenUrl: (String) -> Unit) {
  var filter by rememberSaveable { mutableStateOf("全部") }
  val visible = sponsors.filter { filter == "全部" || it.source == filter }
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("赞助者鸣谢", "感谢 28 位赞助者对开源项目的支持。")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
      listOf("全部", "爱发电", "GitHub", "社区").forEach { value ->
        FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(value) })
      }
    }
    visible.forEach { sponsor ->
      Card(
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Icon(Icons.Rounded.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Column(modifier = Modifier.weight(1f)) {
            Text(sponsor.displayName, style = MaterialTheme.typography.titleSmall)
            Text(sponsor.supportType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text(sponsor.source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
      }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { onOpenUrl(BaseApplication.SPONSOR_URL) }, modifier = Modifier.weight(1f)) {
        Text("赞助项目")
      }
      FilledTonalButton(onClick = { onOpenUrl("https://github.com/sponsors/android-zeros") }, modifier = Modifier.weight(1f)) {
        Text("GitHub Sponsors")
      }
    }
    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("关闭") }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutContributorsSheetContent(
  onClose: () -> Unit,
  onOpenUrl: (String) -> Unit,
  onOpenAll: () -> Unit
) {
  var filter by rememberSaveable { mutableStateOf("全部") }
  val visible = contributors.filter { filter == "全部" || it.role.contains(filter) }
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("项目贡献者", "感谢 16 位贡献者与社区成员的持续协作。")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
      listOf("全部", "核心开发者", "UI", "翻译", "社区").forEach { value ->
        FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(value) })
      }
    }
    visible.forEach { contributor ->
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
          .background(MaterialTheme.colorScheme.surfaceContainerLow)
          .clickable { onOpenUrl("https://github.com/${contributor.username}") }
          .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        ContributorAvatar(contributor.username)
        Column(modifier = Modifier.weight(1f)) {
          Text(contributor.username, style = MaterialTheme.typography.titleSmall)
          Text("${contributor.role} · ${contributor.contribution}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
      }
    }
    FilledTonalButton(onClick = onOpenAll, modifier = Modifier.fillMaxWidth()) { Text("打开完整贡献者列表") }
    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("关闭") }
  }
}

@Composable
fun ChangelogAndDiagnosticsContent(
  onCopyBuildInfo: () -> Unit,
  onOpenUrl: (String) -> Unit
) {
  val context = LocalContext.current
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionHeading("更新日志与环境诊断", "构建版本、设备架构与运行环境摘要。")
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("ZeroStudio ${BuildInfo.VERSION_NAME_SIMPLE}", style = MaterialTheme.typography.titleMedium)
        Text(
          "${IDEBuildConfigProvider.getInstance().cpuAbiName} · ${BuildInfoUtils.getBuildType(context)} · SDK ${android.os.Build.VERSION.SDK_INT}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("CI build · ${BuildInfo.CI_BUILD}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Commit · ${BuildInfo.CI_GIT_COMMIT_HASH}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilledTonalButton(onClick = onCopyBuildInfo, modifier = Modifier.weight(1f)) { Text("复制诊断信息") }
          OutlinedButton(onClick = { onOpenUrl("https://github.com/msmt2018/ZeroStudio/releases") }, modifier = Modifier.weight(1f)) { Text("更新日志") }
        }
      }
    }
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("诊断摘要", style = MaterialTheme.typography.titleSmall)
        }
        Text(BuildInfoUtils.getBuildInfoHeader(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun ContributorAvatar(username: String) {
  Box(
    modifier = Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
    contentAlignment = Alignment.Center
  ) {
    Text(username.take(2).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
