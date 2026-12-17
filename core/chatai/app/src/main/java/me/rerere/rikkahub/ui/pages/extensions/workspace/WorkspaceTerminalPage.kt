package me.rerere.rikkahub.ui.pages.extensions.workspace

import android.graphics.Typeface
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.view.TerminalView
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.RikkahubTheme
import me.rerere.workspace.RootCapabilityProbe
import me.rerere.workspace.WorkspaceRuntimeBackend
import me.rerere.workspace.WorkspaceRuntimeCapability
import me.rerere.workspace.WorkspaceRuntimeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import java.io.File
import org.koin.core.parameter.parametersOf

@Composable
fun WorkspaceTerminalPage(id: String) {
    val vm: WorkspaceDetailVM = koinViewModel(parameters = { parametersOf(id) })
    val state by vm.state.collectAsStateWithLifecycle()

    RikkahubTheme(colorMode = ColorMode.DARK) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = state.workspace?.name?.let { stringResource(R.string.workspace_terminal_title_with_name, it) } ?: stringResource(R.string.workspace_terminal_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = { BackButton() },
                )
            },
        ) { innerPadding ->
            WorkspaceTerminalContent(
                root = state.workspace?.root,
                contentPadding = innerPadding,
            )
        }
    }
}

@Composable
private fun WorkspaceTerminalContent(
    root: String?,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val terminalTextSizePx = with(LocalDensity.current) { 12.sp.roundToPx() }
    val terminalTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }
    var finished by remember(root) { mutableStateOf(false) }
    var settings by remember(root) { mutableStateOf(loadWorkspaceTerminalSettings(context, root.orEmpty())) }
    var backend by remember(root) { mutableStateOf(settings.backend) }
    var rootSessionAuthorized by remember(root) { mutableStateOf(false) }
    var showRuntimeConfig by remember(root) { mutableStateOf(false) }
    var showAuditLog by remember(root) { mutableStateOf(false) }
    var draftSettings by remember(root) { mutableStateOf(settings) }
    var configError by remember(root) { mutableStateOf<String?>(null) }
    var controlDown by remember(root) { mutableStateOf(false) }
    var altDown by remember(root) { mutableStateOf(false) }
    val sessionClient = remember(root) {
        WorkspaceTerminalSessionClient(context.applicationContext) {
            finished = true
        }
    }
    val viewClient = remember(root) {
        WorkspaceTerminalViewClient(context)
    }
    viewClient.controlDown = controlDown
    viewClient.altDown = altDown

    val sessionState by produceState<TerminalSessionUiState>(
        initialValue = TerminalSessionUiState.Loading,
        root,
        sessionClient,
        backend,
        settings,
        rootSessionAuthorized,
    ) {
        value = TerminalSessionUiState.Loading
        val current = root
        value = if (current == null) {
            TerminalSessionUiState.Loading
        } else {
            // rootfs stat 与 RootfsPatcher().patch()/DNS 查询都是阻塞 I/O, 放到 IO 线程执行;
            // TerminalSession 构造内部会创建 Handler, 必须回到主线程执行
            val preparation = withContext(Dispatchers.IO) {
                if (!workspaceRootfsReady(context, current)) {
                    null to null
                } else {
                    val capability = if (backend == WorkspaceRuntimeBackend.CHROOT) RootCapabilityProbe().detect() else null
                    if (backend == WorkspaceRuntimeBackend.CHROOT && capability?.chrootAvailable != true) {
                        capability to false
                    } else {
                        prepareWorkspaceTerminalSession(context, current)
                        capability to true
                    }
                }
            }
            val capability = preparation.first
            when {
                preparation.second == null -> TerminalSessionUiState.NotInstalled
                preparation.second == false -> TerminalSessionUiState.BackendUnavailable(capability)
                backend == WorkspaceRuntimeBackend.CHROOT && !rootSessionAuthorized ->
                    TerminalSessionUiState.RootConfirmationRequired(capability)
                else -> {
                    if (!isActive) return@produceState
                    val createdResult = runCatching {
                        createWorkspaceTerminalSession(
                            context = context,
                            root = current,
                            client = sessionClient,
                            backend = backend,
                            suBinary = capability?.suBinary,
                            settings = settings.copy(backend = backend),
                        )
                    }
                    if (createdResult.isFailure) {
                        if (backend == WorkspaceRuntimeBackend.CHROOT) {
                            runCatching {
                                appendRootSessionAudit(
                                    context, current, settings.copy(backend = backend),
                                    event = "chroot_session_launch_failed",
                                )
                            }
                        }
                        TerminalSessionUiState.Failed(createdResult.exceptionOrNull()?.message ?: "无法启动运行后端")
                    } else {
                        val created = createdResult.getOrThrow()
                        if (backend == WorkspaceRuntimeBackend.CHROOT) {
                            runCatching {
                                appendRootSessionAudit(
                                    context, current, settings.copy(backend = backend),
                                    event = "chroot_session_started",
                                )
                            }
                        }
                        if (!isActive) {
                            created.finishIfRunning()
                            return@produceState
                        }
                        TerminalSessionUiState.Ready(created)
                    }
                }
            }
        }
    }

    if (showRuntimeConfig) {
        WorkspaceRuntimeConfigDialog(
            settings = draftSettings,
            error = configError,
            onSettingsChange = { draftSettings = it },
            onDismiss = { showRuntimeConfig = false },
            onSave = {
                runCatching {
                    WorkspaceRuntimeConfig(
                        backend = backend,
                        workingDirectory = draftSettings.workingDirectory,
                        shell = draftSettings.shell,
                        loginShell = draftSettings.loginShell,
                        environment = draftSettings.environmentMap(),
                        bindDev = draftSettings.bindDev,
                        bindProc = draftSettings.bindProc,
                        bindSys = draftSettings.bindSys,
                    )
                }.onSuccess {
                    settings = draftSettings.copy(backend = backend)
                    if (backend == WorkspaceRuntimeBackend.CHROOT) rootSessionAuthorized = false
                    root?.let { currentRoot -> saveWorkspaceTerminalSettings(context, currentRoot, settings) }
                    showRuntimeConfig = false
                    configError = null
                }.onFailure { configError = it.message ?: "配置无效" }
            },
        )
    }

    if (showAuditLog) {
        RootSessionAuditDialog(onDismiss = { showAuditLog = false })
    }

    val currentState = sessionState
    if (currentState !is TerminalSessionUiState.Ready) {
        Column(
            modifier = Modifier.fillMaxSize().padding(contentPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            WorkspaceRuntimeSelector(
                backend = backend,
                onSelect = {
                    if (it != backend) rootSessionAuthorized = false
                    backend = it
                    settings = settings.copy(backend = it)
                    root?.let { currentRoot -> saveWorkspaceTerminalSettings(context, currentRoot, settings) }
                },
                onConfigure = {
                    draftSettings = settings
                    configError = null
                    showRuntimeConfig = true
                },
                onAudit = { showAuditLog = true },
            )
            when (currentState) {
                is TerminalSessionUiState.NotInstalled -> Text(
                    text = stringResource(R.string.workspace_terminal_not_installed),
                    style = MaterialTheme.typography.bodyLarge,
                )
                is TerminalSessionUiState.BackendUnavailable -> ChrootSimulationPanel(root, currentState.capability, settings.copy(backend = backend))
                is TerminalSessionUiState.RootConfirmationRequired -> {
                    ChrootSimulationPanel(root, currentState.capability, settings.copy(backend = backend))
                    AlertDialog(
                        onDismissRequest = {
                            backend = WorkspaceRuntimeBackend.PROOT
                            settings = settings.copy(backend = WorkspaceRuntimeBackend.PROOT)
                            root?.let { currentRoot -> saveWorkspaceTerminalSettings(context, currentRoot, settings) }
                            rootSessionAuthorized = false
                        },
                        title = { Text("确认启动 Root chroot 会话") },
                        text = {
                            Text(
                                "该会话将以设备 Root 权限执行。chroot 不是安全沙箱，Guest 中的 root 命令可能修改宿主系统、访问设备节点、读取应用可访问的数据或改变挂载状态。ZeroStudio 会记录本次会话的运行配置（不记录环境变量值）；交互式 root shell 中的任意命令无法被可靠地逐条拦截。仅在确认信任当前 Rootfs 和命令来源后继续。"
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                runCatching { appendRootSessionAudit(context, root.orEmpty(), settings.copy(backend = backend)) }
                                    .onSuccess { rootSessionAuthorized = true; configError = null }
                                    .onFailure { configError = "无法写入 Root 会话审计记录，已阻止启动：${it.message}" }
                            }) { Text("记录审计并启动") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                backend = WorkspaceRuntimeBackend.PROOT
                                settings = settings.copy(backend = WorkspaceRuntimeBackend.PROOT)
                                root?.let { currentRoot -> saveWorkspaceTerminalSettings(context, currentRoot, settings) }
                                rootSessionAuthorized = false
                            }) { Text("取消并切换 PRoot") }
                        },
                    )
                    configError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                is TerminalSessionUiState.Failed -> Text(
                    text = "启动失败：${currentState.message}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> Text(
                    text = stringResource(R.string.workspace_terminal_loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                )
            }
        }
        return
    }
    val session = currentState.session

    DisposableEffect(session) {
        onDispose {
            sessionClient.terminalView = null
            viewClient.terminalView = null
            if (backend == WorkspaceRuntimeBackend.CHROOT) {
                runCatching {
                    appendRootSessionAudit(
                        context, root.orEmpty(), settings.copy(backend = backend),
                        event = "chroot_session_view_closed",
                    )
                }
            }
            session.finishIfRunning()
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .imePadding(),
        color = Color.Black,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            WorkspaceRuntimeSelector(
                backend = backend,
                onSelect = {
                    if (it != backend) rootSessionAuthorized = false
                    backend = it
                    settings = settings.copy(backend = it)
                    root?.let { currentRoot -> saveWorkspaceTerminalSettings(context, currentRoot, settings) }
                },
                onConfigure = {
                    draftSettings = settings
                    configError = null
                    showRuntimeConfig = true
                },
                onAudit = { showAuditLog = true },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        TerminalView(viewContext, null).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                            setTextSize(terminalTextSizePx)
                            setTypeface(terminalTypeface)
                            setTerminalViewClient(viewClient)
                            attachSession(session)
                            sessionClient.terminalView = this
                            viewClient.terminalView = this
                            setOnTouchListener { _, event ->
                                if (event.action == MotionEvent.ACTION_UP) {
                                    viewClient.focusAndShowKeyboard()
                                }
                                false
                            }
                            post {
                                viewClient.focusAndShowKeyboard()
                            }
                        }
                    },
                    update = { terminalView ->
                        terminalView.isFocusable = true
                        terminalView.isFocusableInTouchMode = true
                        terminalView.setTextSize(terminalTextSizePx)
                        terminalView.setTypeface(terminalTypeface)
                        terminalView.setTerminalViewClient(viewClient)
                        sessionClient.terminalView = terminalView
                        viewClient.terminalView = terminalView
                        terminalView.setOnTouchListener { _, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                viewClient.focusAndShowKeyboard()
                            }
                            false
                        }
                        terminalView.attachSession(session)
                        terminalView.onScreenUpdated()
                    },
                )
                if (finished) {
                    Text(
                        text = stringResource(R.string.workspace_terminal_exited),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                        .padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                }
            }
            TerminalExtraKeysBar(
                controlDown = controlDown,
                altDown = altDown,
                onControlToggle = { controlDown = !controlDown },
                onAltToggle = { altDown = !altDown },
                onSendText = { session.writeText(it) },
            )
        }
    }
}

@Composable
private fun WorkspaceRuntimeSelector(
    backend: WorkspaceRuntimeBackend,
    onSelect: (WorkspaceRuntimeBackend) -> Unit,
    onConfigure: () -> Unit,
    onAudit: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("运行后端", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TerminalExtraKey("PRoot", selected = backend == WorkspaceRuntimeBackend.PROOT) {
                onSelect(WorkspaceRuntimeBackend.PROOT)
            }
            TerminalExtraKey("chroot", selected = backend == WorkspaceRuntimeBackend.CHROOT) {
                onSelect(WorkspaceRuntimeBackend.CHROOT)
            }
            TerminalExtraKey("配置") { onConfigure() }
            TerminalExtraKey("审计记录", onClick = onAudit)
        }
        Text(
            text = if (backend == WorkspaceRuntimeBackend.PROOT) "用户态运行 · 无需 Root · 默认可用"
            else "系统级 chroot · 需要 Root 授权和 mount 能力",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WorkspaceRuntimeConfigDialog(
    settings: WorkspaceTerminalSettings,
    error: String?,
    onSettingsChange: (WorkspaceTerminalSettings) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("运行环境配置") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = settings.workingDirectory,
                    onValueChange = { onSettingsChange(settings.copy(workingDirectory = it)) },
                    label = { Text("Guest 工作目录") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = settings.shell,
                    onValueChange = { onSettingsChange(settings.copy(shell = it)) },
                    label = { Text("Guest Shell") },
                    singleLine = true,
                )
                RuntimeConfigToggle("Login Shell", settings.loginShell) {
                    onSettingsChange(settings.copy(loginShell = it))
                }
                RuntimeConfigToggle("绑定 /dev", settings.bindDev) {
                    onSettingsChange(settings.copy(bindDev = it))
                }
                RuntimeConfigToggle("绑定 /proc", settings.bindProc) {
                    onSettingsChange(settings.copy(bindProc = it))
                }
                RuntimeConfigToggle("绑定 /sys", settings.bindSys) {
                    onSettingsChange(settings.copy(bindSys = it))
                }
                OutlinedTextField(
                    value = settings.environmentText,
                    onValueChange = { onSettingsChange(settings.copy(environmentText = it)) },
                    label = { Text("环境变量（每行 KEY=VALUE）") },
                    minLines = 3,
                    maxLines = 5,
                )
                Text(
                    "固定共享挂载：应用 workspace → /workspace；技能目录 → /skills。chroot 额外要求 Root 与 bind mount 权限。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("保存并重启会话") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun RootSessionAuditDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val auditText = remember {
        context.filesDir.resolve("audit/root-session-audit.log")
            .takeIf(File::isFile)
            ?.readText(Charsets.UTF_8)
            ?.takeLast(20_000)
            .orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Root chroot 会话审计") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    auditText.ifBlank { "暂无 Root chroot 会话审计记录。" },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "记录包含授权、启动、失败和会话关闭事件；不会保存环境变量值或交互式命令内容。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun RuntimeConfigToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChrootSimulationPanel(root: String?, capability: WorkspaceRuntimeCapability?, settings: WorkspaceTerminalSettings) {
    val context = LocalContext.current
    val auditLog = remember(root) {
        context.filesDir.resolve("audit/root-session-audit.log")
            .takeIf(File::isFile)
            ?.readText(Charsets.UTF_8)
            ?.takeLast(3_000)
            .orEmpty()
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("chroot 配置模拟预览", style = MaterialTheme.typography.titleMedium)
            Text(
                "当前设备未完成 Root 授权检测。下面展示待执行配置，不会伪装成真实 chroot 会话。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Rootfs：files/workspaces/${root.orEmpty()}/linux", style = MaterialTheme.typography.bodySmall)
            val mounts = buildList {
                if (settings.bindDev) add("/dev")
                if (settings.bindProc) add("/proc")
                if (settings.bindSys) add("/sys")
                add("app/files → /workspace")
                add("skills → /skills")
            }
            Text("挂载：${mounts.joinToString("、")}", style = MaterialTheme.typography.bodySmall)
            Text("环境：HOME=/root · TERM=xterm-256color · LANG=C.UTF-8", style = MaterialTheme.typography.bodySmall)
            Text("Shell：${settings.shell}${if (settings.loginShell) " -l" else ""} · 工作目录：${settings.workingDirectory}", style = MaterialTheme.typography.bodySmall)
            Text("自定义环境变量：${settings.environmentText.ifBlank { "无" }}", style = MaterialTheme.typography.bodySmall)
            Text(
                capability?.details?.joinToString("\n").orEmpty().ifBlank { "未检测到可用的 su 授权。" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Text("选择 PRoot 可立即启动；获得 Root 授权后重新选择 chroot 即可再次检测。", style = MaterialTheme.typography.bodySmall)
            Text("Root 会话审计记录", style = MaterialTheme.typography.titleSmall)
            Text(
                auditLog.ifBlank { "暂无审计记录。授权记录保存在应用私有目录 audit/root-session-audit.log。" },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TerminalExtraKeysBar(
    controlDown: Boolean,
    altDown: Boolean,
    onControlToggle: () -> Unit,
    onAltToggle: () -> Unit,
    onSendText: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TerminalExtraKey("ESC") { onSendText("\u001B") }
        TerminalExtraKey("TAB") { onSendText("\t") }
        TerminalExtraKey("CTRL", selected = controlDown, onClick = onControlToggle)
        TerminalExtraKey("ALT", selected = altDown, onClick = onAltToggle)
        TerminalExtraKey("-") { onSendText("-") }
        TerminalExtraKey("/") { onSendText("/") }
        TerminalExtraKey("|") { onSendText("|") }
        TerminalExtraKey("←") { onSendText("\u001B[D") }
        TerminalExtraKey("↓") { onSendText("\u001B[B") }
        TerminalExtraKey("↑") { onSendText("\u001B[A") }
        TerminalExtraKey("→") { onSendText("\u001B[C") }
        TerminalExtraKey("HOME") { onSendText("\u001B[H") }
        TerminalExtraKey("END") { onSendText("\u001B[F") }
    }
}

@Composable
private fun TerminalExtraKey(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        modifier = Modifier
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                },
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
        },
    )
}


/**
 * Durable, privacy-conscious audit record for privileged sessions.
 * Environment values and command text are intentionally excluded.
 */
private fun appendRootSessionAudit(
    context: android.content.Context,
    root: String,
    settings: WorkspaceTerminalSettings,
    event: String = "chroot_session_authorized",
) {
    val rootfs = context.filesDir.resolve("workspaces").resolve(root).resolve("linux").canonicalPath
    val mounts = buildList {
        if (settings.bindDev) add("/dev")
        if (settings.bindProc) add("/proc")
        if (settings.bindSys) add("/sys")
        add("workspace:/workspace")
        add("skills:/skills")
    }
    val environmentKeys = settings.environmentMap().keys.sorted()
    fun field(value: String) = value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace(" ", "\\s")
    val record = listOf(
        "timestamp=${System.currentTimeMillis()}",
        "event=$event",
        "workspace=${field(root)}",
        "rootfs=${field(rootfs)}",
        "shell=${field(settings.shell)}",
        "cwd=${field(settings.workingDirectory)}",
        "loginShell=${settings.loginShell}",
        "mounts=${field(mounts.joinToString(","))}",
        "environmentKeys=${field(environmentKeys.joinToString(","))}",
    ).joinToString(" ") + "\n"
    val auditFile = context.filesDir.resolve("audit/root-session-audit.log")
    check(auditFile.parentFile?.mkdirs() == true || auditFile.parentFile?.isDirectory == true) {
        "Cannot create audit directory"
    }
    auditFile.appendText(record, Charsets.UTF_8)
}

private fun TerminalSession.writeText(text: String) {
    val bytes = text.toByteArray()
    write(bytes, 0, bytes.size)
}

private sealed interface TerminalSessionUiState {
    data object Loading : TerminalSessionUiState
    data object NotInstalled : TerminalSessionUiState
    data class BackendUnavailable(val capability: WorkspaceRuntimeCapability?) : TerminalSessionUiState
    data class RootConfirmationRequired(val capability: WorkspaceRuntimeCapability?) : TerminalSessionUiState
    data class Failed(val message: String) : TerminalSessionUiState
    data class Ready(val session: TerminalSession) : TerminalSessionUiState
}
