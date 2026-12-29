package com.zerostudio.idea.terminal.ui.screens.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings as SettingsIcon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.rk.components.compose.preferences.base.PreferenceColumn
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.switch.PreferenceSwitch
import com.zerostudio.idea.terminal.R
import com.zerostudio.idea.terminal.resources.drawables
import com.zerostudio.idea.terminal.resources.string
import com.zerostudio.idea.terminal.resources.strings
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalog
import com.zerostudio.idea.terminal.ui.components.TerminalEnvironmentSegmentedSelector
import com.zerostudio.idea.terminal.ui.components.TerminalEnvironmentOption
import com.zerostudio.idea.terminal.ui.components.terminalEnvironmentDescriptionRes
import com.zerostudio.idea.terminal.ui.components.terminalEnvironmentFromWorkingMode
import com.zerostudio.idea.terminal.ui.components.terminalEnvironmentToWorkingMode
import com.zerostudio.idea.terminal.ui.components.workingModeIsRoot
import com.zerostudio.idea.terminal.update.GitHubAppUpdater
import java.text.NumberFormat
import kotlin.math.roundToInt

private enum class SettingsPage(val title: Int, val summary: Int) {
    TERMINAL(strings.settings_terminal_and_sessions, strings.settings_terminal_summary),
    KEYBOARD(strings.settings_keyboard_and_input, strings.settings_keyboard_summary),
    APPEARANCE(strings.settings_appearance_and_layout, strings.settings_appearance_summary),
    PERMISSIONS(strings.permissions, strings.settings_permissions_summary),
    ABOUT(R.string.about_termix_title, R.string.about_termix_summary),
}


@Composable
fun Settings(navController: NavController) {
    val settingsViewModel: TerminalSettingsViewModel = viewModel()
    Settings(navController = navController, viewModel = settingsViewModel)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Settings(navController: NavController, viewModel: TerminalSettingsViewModel) {
    DisposableEffect(viewModel) {
        viewModel.setSettingsPageVisible(true)
        onDispose { viewModel.setSettingsPageVisible(false) }
    }
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val context = LocalContext.current
    val updater = remember(context) { GitHubAppUpdater.from(context) }

    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val wide = maxWidth >= 600.dp
        val menuWidth = (maxWidth * 0.34f).coerceIn(224.dp, 300.dp)
        val detailPage = page ?: SettingsPage.TERMINAL.takeIf { wide }
        BackHandler(enabled = !wide && page != null) { page = null }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (wide) strings.settings else page?.title ?: strings.settings)) },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (!wide && page != null) page = null else navController.popBackStack()
                        }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(strings.settings_back))
                        }
                    },
                )
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (wide || detailPage == null) {
                    SettingsMenu(
                        modifier = if (wide) Modifier.width(menuWidth) else Modifier.fillMaxWidth(),
                        selectedPage = detailPage.takeIf { wide },
                        hasUpdater = updater != null,
                        onSelect = { page = it },
                    )
                }
                if (wide) VerticalDivider()
                if (detailPage != null) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (wide) {
                            Text(
                                text = stringResource(detailPage.title),
                                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                                    .semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        key(detailPage) {
                            PreferenceColumn(
                                contentPadding = PaddingValues(),
                                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when (detailPage) {
                                    SettingsPage.TERMINAL -> TerminalSettings(viewModel)
                                    SettingsPage.KEYBOARD -> KeyboardSettings(viewModel)
                                    SettingsPage.APPEARANCE -> AppearanceSettings(viewModel)
                                    SettingsPage.PERMISSIONS -> PermissionSettings()
                                    SettingsPage.ABOUT -> AboutTermix(updater)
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
private fun SettingsMenu(
    modifier: Modifier,
    selectedPage: SettingsPage?,
    hasUpdater: Boolean,
    onSelect: (SettingsPage) -> Unit,
) {
    val categories: @Composable () -> Unit = {
        SettingsPage.entries.forEach { category ->
            val summary = if (category == SettingsPage.ABOUT && !hasUpdater) {
                R.string.about_termix_version_only
            } else category.summary
            SettingsLink(
                title = stringResource(category.title),
                summary = if (selectedPage == null) stringResource(summary) else null,
                icon = {
                    val tint = if (category == selectedPage) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else MaterialTheme.colorScheme.primary
                    when (category) {
                        SettingsPage.TERMINAL -> Icon(painterResource(drawables.terminal), null, tint = tint)
                        SettingsPage.KEYBOARD -> Icon(Icons.Outlined.Edit, null, tint = tint)
                        SettingsPage.APPEARANCE -> Icon(Icons.Outlined.SettingsIcon, null, tint = tint)
                        SettingsPage.PERMISSIONS -> Icon(Icons.Outlined.Lock, null, tint = tint)
                        SettingsPage.ABOUT -> Icon(Icons.Outlined.Info, null, tint = tint)
                    }
                },
                selected = selectedPage?.let { it == category },
                onClick = { onSelect(category) },
            )
        }
    }
    PreferenceColumn(PaddingValues(), modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selectedPage != null) {
            Column(Modifier.padding(horizontal = 12.dp).selectableGroup()) { categories() }
        } else {
            PreferenceGroup(dividerStartIndent = 16.dp, dividerEndIndent = 16.dp, content = categories)
        }
        PreferenceGroup(heading = stringResource(strings.settings_help_and_diagnostics)) {
            DiagnosticLogPreference()
        }
    }
}

@Composable
internal fun SettingsLink(
    title: String,
    summary: String? = null,
    value: String? = null,
    icon: (@Composable () -> Unit)? = null,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    val interaction = if (selected == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        val shape = MaterialTheme.shapes.large
        val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        Modifier.clip(shape).background(background).selectable(selected, role = Role.Tab, onClick = onClick)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (selected == null) 56.dp else 48.dp)
            .then(interaction)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected == true) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (value != null) {
            Text(value, Modifier.widthIn(max = 128.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected == null) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class TerminalSetting(val title: Int) {
    ENVIRONMENT(strings.default_working_mode),
    SHELL(strings.default_shell),
    LAST_SESSION(strings.close_last_session),
    SCROLLBACK(strings.scrollback_lines),
}

@Composable
private fun TerminalSettings(viewModel: TerminalSettingsViewModel) {
    var editing by rememberSaveable { mutableStateOf<TerminalSetting?>(null) }
    val settings by viewModel.state.collectAsState()
    val context = LocalContext.current
    val environment = terminalEnvironmentFromWorkingMode(settings.workingMode)
    val root = workingModeIsRoot(settings.workingMode)
    val environmentName = stringResource(environment.labelRes)
    val format = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
    val rootfsCatalogEntries = remember(context) {
        runCatching { RootfsCatalog.load(context) }.getOrDefault(emptyList())
    }
    val ubuntuVersionOptions = remember(rootfsCatalogEntries) {
        settingsRootfsVersionOptions(
            rootfsCatalogEntries,
            listOf(RootfsCatalog.UBUNTU_WSL_STANDARD, RootfsCatalog.UBUNTU_BASE_MINIMAL),
            Build.SUPPORTED_ABIS,
            TerminalEnvironmentOption.UBUNTU.versions,
        )
    }
    val debianVersionOptions = remember(rootfsCatalogEntries) {
        settingsRootfsVersionOptions(
            rootfsCatalogEntries,
            listOf(RootfsCatalog.DEBIAN_LXC_DEFAULT, RootfsCatalog.DEBIAN_LXC_CLOUD),
            Build.SUPPORTED_ABIS,
            TerminalEnvironmentOption.DEBIAN.versions,
        )
    }
    val environmentVersionOptions = if (environment == TerminalEnvironmentOption.DEBIAN) {
        debianVersionOptions
    } else {
        ubuntuVersionOptions
    }


    PreferenceGroup(heading = stringResource(strings.settings_startup)) {
        SettingsLink(
            title = stringResource(TerminalSetting.ENVIRONMENT.title),
            value = if (root) stringResource(strings.settings_root_environment, environmentName) else environmentName,
            onClick = { editing = TerminalSetting.ENVIRONMENT },
        )
        SettingsLink(title = stringResource(TerminalSetting.SHELL.title), value = shellName(settings.defaultShell)) {
            editing = TerminalSetting.SHELL
        }
    }

    PreferenceGroup(heading = "Linux Rootfs 运行后端") {
        Column(Modifier.selectableGroup()) {
            SettingsChoice("PRoot", "默认后端。兼容范围广，普通用户态运行，不需要 Android Root。", settings.rootfsExecutionBackend == "proot") {
                viewModel.setRootfsExecutionBackend("proot")
            }
            SettingsChoice(
                "proroot",
                if (Build.VERSION.SDK_INT >= 26 && Build.SUPPORTED_ABIS.contains("arm64-v8a")) "ARM64 专用；通过 SHA-256 校验的上游 v1.2.8 二进制。" else "当前设备不支持：需要 Android 8.0+ 和 arm64-v8a。",
                settings.rootfsExecutionBackend == "proroot",
            ) {
                if (Build.VERSION.SDK_INT >= 26 && Build.SUPPORTED_ABIS.contains("arm64-v8a")) {
                    viewModel.setRootfsExecutionBackend("proroot")
                }
            }
            SettingsChoice(
                "chroot",
                "需要设备已获得 Android Root；当前运行链路尚未完成隔离挂载与审计，暂不可选。",
                settings.rootfsExecutionBackend == "chroot",
                enabled = false,
            ) {}
        }
        Text(
            "proroot © coderred · upstream v1.2.8 · Proprietary binary license. See terminal/docs/proroot-runtime.md.",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    PreferenceGroup(heading = stringResource(strings.settings_sessions)) {
        SettingsLink(
            title = stringResource(TerminalSetting.LAST_SESSION.title),
            value = stringResource(closeBehaviorTitle(settings.closeLastSessionBehavior)),
            onClick = { editing = TerminalSetting.LAST_SESSION },
        )
        SettingsLink(title = stringResource(TerminalSetting.SCROLLBACK.title), value = format.format(settings.scrollbackLines)) {
            editing = TerminalSetting.SCROLLBACK
        }
    }

    editing?.let { setting ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(setting.title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (setting) {
                        TerminalSetting.ENVIRONMENT -> {
                            Text(stringResource(terminalEnvironmentDescriptionRes(environment, root)))
                            TerminalEnvironmentSegmentedSelector(
                                selectedEnvironment = environment,
                                onSelected = { selected ->
                                    viewModel.setWorkingMode(terminalEnvironmentToWorkingMode(selected, root))
                                    val options = if (selected == TerminalEnvironmentOption.DEBIAN) {
                                        debianVersionOptions
                                    } else {
                                        ubuntuVersionOptions
                                    }
                                    val recommended = options.firstOrNull { it.recommended } ?: options.firstOrNull()
                                    recommended?.let { option ->
                                        viewModel.setLinuxDistributionVersion(option.url)
                                        if (selected == TerminalEnvironmentOption.DEBIAN) {
                                            viewModel.setDebianDistributionVersion(option.url)
                                        }
                                    }
                                    viewModel.setUseCustomRootfsUrl(false)
                                },
                            )
                            if (environmentVersionOptions.isNotEmpty()) {
                                val isDebian = environment == TerminalEnvironmentOption.DEBIAN
                                val storedVersion = if (isDebian) settings.debianDistributionVersion else settings.linuxDistributionVersion
                                val matchedVersion = environmentVersionOptions.firstOrNull { it.url == storedVersion }
                                    ?: environmentVersionOptions.firstOrNull {
                                        it.label.contains(storedVersion, ignoreCase = true) ||
                                            it.release.equals(storedVersion, ignoreCase = true)
                                    }
                                    ?: environmentVersionOptions.firstOrNull { it.recommended }
                                Column(Modifier.selectableGroup()) {
                                    environmentVersionOptions.forEach { option ->
                                        SettingsChoice(
                                            title = option.label,
                                            summary = option.detail,
                                            selected = option.url == matchedVersion?.url,
                                        ) {
                                            viewModel.setLinuxDistributionVersion(option.url)
                                            viewModel.setUseCustomRootfsUrl(false)
                                            if (isDebian) {
                                                viewModel.setDebianDistributionVersion(option.url)
                                            }
                                        }
                                    }
                                }
                            }
                            val changeCustomRootfsUrl: (Boolean) -> Unit = { enabled ->
                                viewModel.setUseCustomRootfsUrl(enabled)
                            }
                            PreferenceSwitch(
                                checked = settings.useCustomRootfsUrl,
                                onCheckedChange = changeCustomRootfsUrl,
                                label = "自定义 Rootfs 下载 URL",
                                description = "启用后使用下方 HTTPS Rootfs 归档直链，覆盖预设发行版来源。",
                                onClick = { changeCustomRootfsUrl(!settings.useCustomRootfsUrl) },
                            )
                            if (settings.useCustomRootfsUrl) {
                                OutlinedTextField(
                                    value = settings.customRootfsUrl,
                                    onValueChange = {
                                        viewModel.setCustomRootfsUrl(it)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Rootfs 下载 URL") },
                                    placeholder = { Text("https://.../rootfs.tar.gz") },
                                    supportingText = {
                                        Text("仅支持 HTTPS 直接归档：.tar.gz、.tar.xz、.tgz、.txz 或 .wsl；普通网页和磁盘镜像不接受。")
                                    },
                                    maxLines = 4,
                                )
                            }
                            if (environment.supportsRoot) {
                                val changeRoot: (Boolean) -> Unit = {
                                    viewModel.setWorkingMode(terminalEnvironmentToWorkingMode(environment, it))
                                }
                                PreferenceSwitch(
                                    checked = root,
                                    onCheckedChange = changeRoot,
                                    label = stringResource(strings.terminal_env_root_toggle),
                                    description = stringResource(strings.terminal_env_root_toggle_desc, environmentName),
                                    onClick = { changeRoot(!root) },
                                )
                            } else {
                                Text(stringResource(strings.terminal_env_android_root_unavailable_title))
                                Text(stringResource(strings.terminal_env_android_root_unavailable_desc))
                            }
                        }
                        TerminalSetting.SHELL -> Column(Modifier.selectableGroup()) {
                            for ((option, description) in shellDescriptions) {
                                SettingsChoice(shellName(option), stringResource(description), settings.defaultShell == option) {
                                    viewModel.setDefaultShell(option)
                                }
                            }
                        }
                        TerminalSetting.LAST_SESSION -> Column(Modifier.selectableGroup()) {
                            for ((option, description) in closeDescriptions) {
                                SettingsChoice(stringResource(closeBehaviorTitle(option)), stringResource(description), settings.closeLastSessionBehavior == option) {
                                    viewModel.setCloseLastSessionBehavior(option)
                                }
                            }
                        }
                        TerminalSetting.SCROLLBACK -> {
                            val index = scrollbackSteps.indexOfFirst { it >= settings.scrollbackLines }
                                .takeIf { it >= 0 } ?: scrollbackSteps.lastIndex
                            Text(format.format(settings.scrollbackLines))
                            Slider(
                                value = index.toFloat(),
                                onValueChange = {
                                    viewModel.setScrollbackLines(scrollbackSteps[it.roundToInt().coerceIn(scrollbackSteps.indices)])
                                },
                                steps = scrollbackSteps.size - 2,
                                valueRange = 0f..scrollbackSteps.lastIndex.toFloat(),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(format.format(scrollbackSteps.first()), style = MaterialTheme.typography.labelSmall)
                                Text(format.format(scrollbackSteps.last()), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(strings.settings_done)) }
            },
        )
    }
}

@Composable
private fun SettingsChoice(
    title: String,
    summary: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun shellName(shell: Int): String = when (shell) {
    ShellType.ASH -> "Ash"
    ShellType.ZSH -> "Zsh"
    else -> "Bash"
}

private fun closeBehaviorTitle(behavior: Int): Int = when (behavior) {
    CloseLastSessionBehavior.NEW_SESSION -> strings.close_last_session_new
    else -> strings.close_last_session_exit
}

private val shellDescriptions = listOf(
    ShellType.BASH to strings.shell_bash_desc,
    ShellType.ASH to strings.shell_ash_desc,
    ShellType.ZSH to strings.shell_zsh_desc,
)
private val closeDescriptions = listOf(
    CloseLastSessionBehavior.EXIT_APP to strings.close_last_session_exit_desc,
    CloseLastSessionBehavior.NEW_SESSION to strings.close_last_session_new_desc,
)
private val scrollbackSteps = listOf(500, 1000, 2000, 3000, 5000, 8000, 10000, 20000, 50000)


private data class SettingsRootfsVersionOption(
    val url: String,
    val label: String,
    val detail: String,
    val release: String,
    val recommended: Boolean,
)

private fun settingsRootfsVersionOptions(
    entries: List<me.zerostudio.rootfscatalog.RootfsCatalogEntry>,
    sourceIds: List<String>,
    supportedAbis: Array<String>,
    fallbackVersions: List<String>,
): List<SettingsRootfsVersionOption> {
    val preferredArchitecture = supportedAbis.firstNotNullOfOrNull(RootfsCatalog::archiveArchitecture)
    val catalogOptions = sourceIds.flatMap { sourceId ->
        RootfsCatalog.versions(entries, sourceId, supportedAbis)
    }
        .filter { preferredArchitecture == null || it.architecture == preferredArchitecture }
        .map { version ->
            val profile = when (version.profile) {
                "standard" -> "WSL 标准版"
                "minimal" -> "Base 最小版"
                "default" -> "LXC Default"
                "cloud" -> "LXC Cloud"
                else -> version.profile
            }
            SettingsRootfsVersionOption(
                url = version.latest.url,
                label = "${version.releaseLabel} · $profile",
                detail = "${version.architecture} · ${if (version.recommended) "推荐版本" else "可安装版本"}",
                release = version.release,
                recommended = version.recommended,
            )
        }
        .distinctBy(SettingsRootfsVersionOption::url)
    if (catalogOptions.isNotEmpty()) return catalogOptions

    return fallbackVersions.map { version ->
        SettingsRootfsVersionOption(
            url = version,
            label = version,
            detail = "兼容版本目录",
            release = version,
            recommended = UbuntuRootfsCatalog.isRecommended(version),
        )
    }
}
