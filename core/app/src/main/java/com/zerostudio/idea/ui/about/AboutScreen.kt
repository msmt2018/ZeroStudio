/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.about

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Web
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zerostudio.idea.contributors.GitHubContributor
import com.zerostudio.idea.contributors.CrowdinTranslator
import com.zerostudio.idea.viewmodel.ContributorsViewModel
import com.zerostudio.idea.utils.getConnectionInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioFoldAwareTwoPaneLayout
import com.zerostudio.idea.common.compose.adaptive.rememberZeroStudioFoldableInfo
import com.zerostudio.idea.common.compose.adaptive.ZeroStudioWindowClass
import com.zerostudio.idea.common.compose.adaptive.rememberZeroStudioWindowClass
import com.zerostudio.idea.buildinfo.BuildInfo
import com.zerostudio.idea.app.BaseApplication
import com.zerostudio.idea.app.configuration.IDEBuildConfigProvider
import com.zerostudio.idea.utils.BuildInfoUtils

private enum class AboutDetailPane { CONTRIBUTORS, LICENSES, CHANGELOG }
private enum class AboutSheetType { LICENSES, SPONSORS, CONTRIBUTORS, CHANGELOG }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
  onBack: () -> Unit,
  onOpenUrl: (String) -> Unit,
  onOpenEmail: () -> Unit,
  onCopyBuildInfo: () -> Unit,
  showTopBar: Boolean = true
) {
  val foldableInfo = rememberZeroStudioFoldableInfo()
  val widthClass = if (foldableInfo.isSeparating) ZeroStudioWindowClass.EXPANDED else rememberZeroStudioWindowClass()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val contributorsViewModel: ContributorsViewModel = viewModel()
  var githubContributors by remember { mutableStateOf(emptyList<GitHubContributor>()) }
  var crowdinTranslators by remember { mutableStateOf(emptyList<CrowdinTranslator>()) }
  val contributorItems = remember(githubContributors, crowdinTranslators) {
    githubContributors.map { contributor ->
      AboutContributorUi(
        username = contributor.username,
        role = "GitHub",
        contributionLabel = "${contributor.contributions} contributions",
        profileUrl = contributor.profileUrl,
        avatarUrl = contributor.avatarUrl
      )
    } + crowdinTranslators.map { translator ->
      AboutContributorUi(
        username = translator.username,
        role = "翻译",
        contributionLabel = "Crowdin translator",
        profileUrl = translator.profileUrl,
        avatarUrl = translator.avatarUrl
      )
    }
  }
  val contributorSummary = if (contributorItems.isEmpty()) {
    "离线或暂无贡献者数据"
  } else {
    "GitHub ${githubContributors.size} · Crowdin ${crowdinTranslators.size}"
  }
  DisposableEffect(lifecycleOwner, contributorsViewModel) {
    val githubObserver = Observer<List<GitHubContributor>> { githubContributors = it }
    val crowdinObserver = Observer<List<CrowdinTranslator>> { crowdinTranslators = it }
    contributorsViewModel._githubContributors.observe(lifecycleOwner, githubObserver)
    contributorsViewModel._crowdinTranslators.observe(lifecycleOwner, crowdinObserver)
    onDispose {
      contributorsViewModel._githubContributors.removeObserver(githubObserver)
      contributorsViewModel._crowdinTranslators.removeObserver(crowdinObserver)
    }
  }
  LaunchedEffect(contributorsViewModel) {
    if (getConnectionInfo(context).isConnected) contributorsViewModel.fetchAll()
  }
  val haptic = LocalHapticFeedback.current
  var activePane by rememberSaveable { mutableStateOf(AboutDetailPane.CONTRIBUTORS) }
  var activeSheet by rememberSaveable { mutableStateOf<AboutSheetType?>(null) }

  Scaffold(
    topBar = {
      if (showTopBar) {
        TopAppBar(
          navigationIcon = {
            IconButton(onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onBack()
            }) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
          },
          title = { Text(if (widthClass == ZeroStudioWindowClass.COMPACT) "关于" else "关于 ZeroStudio") },
          actions = {
            if (widthClass != ZeroStudioWindowClass.COMPACT) {
              AssistChip(
                onClick = onCopyBuildInfo,
                label = {
                  Text(
                    "v${BuildInfo.VERSION_NAME_SIMPLE} · ${IDEBuildConfigProvider.getInstance().cpuAbiName}"
                  )
                }
              )
            }
          }
        )
      }
    }
  ) { innerPadding ->
    when (widthClass) {
      ZeroStudioWindowClass.EXPANDED -> {
        ZeroStudioFoldAwareTwoPaneLayout(
          modifier = Modifier.fillMaxSize().padding(innerPadding),
          masterWidth = 380.dp,
          master = {
            Column(
              modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
              HeroIdentityCard(onCopyBuildInfo = onCopyBuildInfo, onOpenUrl = onOpenUrl)
              MasterNavigationCard(
                activePane = activePane,
                onSelectPane = {
                  haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                  activePane = it
                },
                onOpenUrl = onOpenUrl,
                onOpenEmail = onOpenEmail
              )
              SponsorshipSupportCard(onOpenSponsors = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                activeSheet = AboutSheetType.SPONSORS
              }, onOpenUrl = onOpenUrl)
            }
          },
          detail = {
            AnimatedContent(
              targetState = activePane,
              transitionSpec = {
                (fadeIn(tween(220)) + slideInVertically(
                  animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                  ),
                  initialOffsetY = { it / 16 }
                )) togetherWith fadeOut(tween(150))
              },
              label = "about_detail_transition"
            ) { pane ->
              AboutDetailContent(
                pane = pane,
                contributors = contributorItems,
                onOpenUrl = onOpenUrl,
                onOpenAll = { activeSheet = AboutSheetType.CONTRIBUTORS },
                onCopyBuildInfo = onCopyBuildInfo
              )
            }
          }
        )
      }

      ZeroStudioWindowClass.MEDIUM -> {
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
          ) {
            NavigationRailItem(
              selected = activePane == AboutDetailPane.CONTRIBUTORS,
              onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); activePane = AboutDetailPane.CONTRIBUTORS },
              icon = { Icon(Icons.Rounded.Group, contentDescription = null) },
              label = { Text("贡献") }
            )
            NavigationRailItem(
              selected = activePane == AboutDetailPane.LICENSES,
              onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); activePane = AboutDetailPane.LICENSES },
              icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
              label = { Text("协议") }
            )
            NavigationRailItem(
              selected = activePane == AboutDetailPane.CHANGELOG,
              onClick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); activePane = AboutDetailPane.CHANGELOG },
              icon = { Icon(Icons.Rounded.History, contentDescription = null) },
              label = { Text("诊断") }
            )
          }
          VerticalDivider(modifier = Modifier.fillMaxHeight().width(1.dp))
          Column(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
              .verticalScroll(rememberScrollState())
              .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
          ) {
            HeroIdentityCard(onCopyBuildInfo = onCopyBuildInfo, onOpenUrl = onOpenUrl)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              val tabs = listOf(
                AboutDetailPane.CONTRIBUTORS to "贡献与鸣谢",
                AboutDetailPane.LICENSES to "开源协议",
                AboutDetailPane.CHANGELOG to "更新日志与环境"
              )
              tabs.forEachIndexed { index, (pane, label) ->
                SegmentedButton(
                  selected = activePane == pane,
                  onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    activePane = pane
                  },
                  shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size)
                ) { Text(label) }
              }
            }
            AboutDetailContent(
              pane = activePane,
              contributors = contributorItems,
              onOpenUrl = onOpenUrl,
              onOpenAll = { activeSheet = AboutSheetType.CONTRIBUTORS },
              onCopyBuildInfo = onCopyBuildInfo
            )
            SponsorshipSupportCard(
              onOpenSponsors = { activeSheet = AboutSheetType.SPONSORS },
              onOpenUrl = onOpenUrl
            )
          }
        }
      }

      else -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          HeroIdentityCard(onCopyBuildInfo = onCopyBuildInfo, onOpenUrl = onOpenUrl)
          CompactContributorsSummaryCard(
            contributors = contributorItems.take(5),
            summary = contributorSummary,
            onOpenAll = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              activeSheet = AboutSheetType.CONTRIBUTORS
            }
          )
          SponsorshipSupportCard(
            onOpenSponsors = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              activeSheet = AboutSheetType.SPONSORS
            },
            onOpenUrl = onOpenUrl
          )
          CompactInfoLinksCard(
            onOpenLicenses = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              activeSheet = AboutSheetType.LICENSES
            },
            onOpenChangelog = {
              haptic.performHapticFeedback(HapticFeedbackType.LongPress)
              activeSheet = AboutSheetType.CHANGELOG
            }
          )
          SocialLinksCard(onOpenUrl = onOpenUrl, onOpenEmail = onOpenEmail)
        }
      }
    }
  }

  if (activeSheet != null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { activeSheet = null },
      sheetState = sheetState,
      shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
      containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
      ) {
        when (activeSheet) {
          AboutSheetType.LICENSES -> AboutLicensesSheetContent(onClose = { activeSheet = null }, onOpenUrl = onOpenUrl)
          AboutSheetType.SPONSORS -> AboutSponsorsSheetContent(onClose = { activeSheet = null }, onOpenUrl = onOpenUrl)
          AboutSheetType.CONTRIBUTORS -> AboutContributorsSheetContent(
            contributors = contributorItems,
            onOpenUrl = onOpenUrl,
            onClose = { activeSheet = null }
          )
          AboutSheetType.CHANGELOG -> ChangelogAndDiagnosticsContent(onCopyBuildInfo = onCopyBuildInfo, onOpenUrl = onOpenUrl)
          null -> Unit
        }
        Spacer(Modifier.height(24.dp))
      }
    }
  }
}

@Composable
private fun HeroIdentityCard(onCopyBuildInfo: () -> Unit, onOpenUrl: (String) -> Unit) {
  val official = BuildInfoUtils.isOfficialBuild(androidx.compose.ui.platform.LocalContext.current)
  val buildType = BuildInfoUtils.getBuildType(androidx.compose.ui.platform.LocalContext.current).lowercase()
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
  ) {
    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
          modifier = Modifier.size(60.dp),
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.primaryContainer
        ) {
          Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.padding(14.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(modifier = Modifier.weight(1f)) {
          Text("ZeroStudio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
          Text("Android 开发工作站", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Text("Kotlin · Gradle · NDK · Terminal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
      }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onCopyBuildInfo).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column {
          Text("Version ${BuildInfo.VERSION_NAME_SIMPLE}", style = MaterialTheme.typography.titleSmall)
          Text(
            "${IDEBuildConfigProvider.getInstance().cpuAbiName} · $buildType · ${if (official) "official" else "unofficial"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Icon(Icons.Rounded.Code, contentDescription = "复制构建信息", tint = MaterialTheme.colorScheme.primary)
      }
      FilledTonalButton(onClick = { onOpenUrl(BuildInfo.PROJECT_SITE) }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Web, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("访问项目官网")
      }
    }
  }
}

@Composable
private fun MasterNavigationCard(
  activePane: AboutDetailPane,
  onSelectPane: (AboutDetailPane) -> Unit,
  onOpenUrl: (String) -> Unit,
  onOpenEmail: () -> Unit
) {
  Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      NavigationDrawerItem(
        icon = { Icon(Icons.Rounded.Group, contentDescription = null) },
        label = { Text("项目贡献者与赞助鸣谢") },
        selected = activePane == AboutDetailPane.CONTRIBUTORS,
        onClick = { onSelectPane(AboutDetailPane.CONTRIBUTORS) }
      )
      NavigationDrawerItem(
        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
        label = {
          Column {
            Text("开源组件与协议声明")
            Text("Open Source & License — GNU GPLv3", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        selected = activePane == AboutDetailPane.LICENSES,
        onClick = { onSelectPane(AboutDetailPane.LICENSES) }
      )
      NavigationDrawerItem(
        icon = { Icon(Icons.Rounded.History, contentDescription = null) },
        label = {
          Column {
            Text("更新日志与环境诊断")
            Text("Build information and diagnostics", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        selected = activePane == AboutDetailPane.CHANGELOG,
        onClick = { onSelectPane(AboutDetailPane.CHANGELOG) }
      )
      HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onOpenUrl(BuildInfo.REPO_URL) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(Icons.Rounded.Code, contentDescription = null)
        Column(modifier = Modifier.weight(1f)) {
          Text("GitHub 开源仓库", style = MaterialTheme.typography.titleSmall)
          Text("github.com/msmt2018/ZeroStudio", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
      }
      Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenEmail).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(Icons.Rounded.Send, contentDescription = null)
        Column(modifier = Modifier.weight(1f)) {
          Text("官方社区与联系", style = MaterialTheme.typography.titleSmall)
          Text("Telegram 频道 · 官网 · 邮箱", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
      }
    }
  }
}

@Composable
private fun CompactContributorsSummaryCard(
  contributors: List<AboutContributorUi>,
  summary: String,
  onOpenAll: () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenAll),
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
          Text("项目贡献者", style = MaterialTheme.typography.titleMedium)
          Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
      }
      Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        contributors.forEach { contributor ->
          ContributorAvatar(contributor.username, contributor.avatarUrl, size = 34.dp)
        }
        if (contributors.isEmpty()) {
          Surface(modifier = Modifier.size(34.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(contentAlignment = Alignment.Center) {
              Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
          }
        }
        Spacer(Modifier.weight(1f))
        FilledTonalButton(onClick = onOpenAll) { Text("查看全部") }
      }
    }
  }
}

@Composable
private fun SponsorshipSupportCard(onOpenSponsors: () -> Unit, onOpenUrl: (String) -> Unit) {
  Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
          Text("赞助者鸣谢", style = MaterialTheme.typography.titleMedium)
          Text("纯自愿非商业赞赏 · 28 位赞助者", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Text("所有赞赏均用于维持测试设备、CI 构建服务器与开源生态维护。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { onOpenUrl(BaseApplication.SPONSOR_URL) }, modifier = Modifier.weight(1f)) {
          Icon(Icons.Rounded.Favorite, contentDescription = null)
          Spacer(Modifier.width(5.dp))
          Text("爱发电")
        }
        FilledTonalButton(onClick = { onOpenUrl("https://github.com/sponsors/android-zeros") }, modifier = Modifier.weight(1f)) {
          Icon(Icons.Rounded.Code, contentDescription = null)
          Spacer(Modifier.width(5.dp))
          Text("GitHub")
        }
      }
      Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSponsors).padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
        Text("查看鸣谢名单  ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      }
    }
  }
}

@Composable
private fun CompactInfoLinksCard(onOpenLicenses: () -> Unit, onOpenChangelog: () -> Unit) {
  Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(modifier = Modifier.padding(8.dp)) {
      AboutActionRow("开源组件与协议声明", "第三方组件 · GNU GPLv3", Icons.Rounded.Info, onOpenLicenses)
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      AboutActionRow("更新日志与环境诊断", "版本信息 · 构建环境 · 诊断摘要", Icons.Rounded.History, onOpenChangelog)
    }
  }
}

@Composable
private fun SocialLinksCard(onOpenUrl: (String) -> Unit, onOpenEmail: () -> Unit) {
  Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(modifier = Modifier.padding(8.dp)) {
      AboutActionRow("项目官网", BuildInfo.PROJECT_SITE, Icons.Rounded.Web) { onOpenUrl(BuildInfo.PROJECT_SITE) }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      AboutActionRow("联系邮箱", "发送邮件给项目团队", Icons.Rounded.Send, onOpenEmail)
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      AboutActionRow("Telegram 讨论组", "官方讨论与技术交流", Icons.Rounded.Send) { onOpenUrl(BaseApplication.TELEGRAM_GROUP_URL) }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      AboutActionRow("Telegram 频道", "项目公告与更新", Icons.Rounded.Send) { onOpenUrl(BaseApplication.TELEGRAM_CHANNEL_URL) }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
      AboutActionRow("参与贡献", "贡献指南与代码协作", Icons.Rounded.Code) { onOpenUrl(BaseApplication.CONTRIBUTOR_GUIDE_URL) }
    }
  }
}

@Composable
private fun AboutActionRow(title: String, summary: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun AboutDetailContent(
  pane: AboutDetailPane,
  contributors: List<AboutContributorUi>,
  onOpenUrl: (String) -> Unit,
  onOpenAll: () -> Unit,
  onCopyBuildInfo: () -> Unit
) {
  when (pane) {
    AboutDetailPane.CONTRIBUTORS -> ContributorsDetailContent(contributors = contributors, onOpenUrl = onOpenUrl, onOpenAll = onOpenAll)
    AboutDetailPane.LICENSES -> OpenSourceLicensesContent(onOpenUrl = onOpenUrl)
    AboutDetailPane.CHANGELOG -> ChangelogAndDiagnosticsContent(onCopyBuildInfo = onCopyBuildInfo, onOpenUrl = onOpenUrl)
  }
}
