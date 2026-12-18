package com.zerostudio.idea.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.state.ToggleableState
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.getWorkInfosForUniqueWorkFlow
import com.zerostudio.idea.environment.EnvironmentBootstrapWorker
import com.zerostudio.idea.environment.EnvironmentInstallWorker
import com.zerostudio.idea.fragments.onboarding.OdSdkSetupViewModel
import com.zerostudio.idea.repository.sdkmanager.SdkChecker
import com.zerostudio.idea.repository.sdkmanager.models.SdkTreeNode
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.libcommons.TerminalCommand
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.settings.Settings as TerminalSettings
import com.zerostudio.idea.terminal.termux_exec.launchInternalTerminal
import com.zerostudio.idea.terminal.ui.screens.terminal.Rootfs
import com.zerostudio.idea.ui.compose.adaptive.ZeroStudioAdaptiveLayout
import com.zerostudio.idea.ui.compose.glass.ZeroStudioAmbientBackground
import com.zerostudio.idea.utils.Environment
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class OnboardingStep(val label: String) {
    Welcome("欢迎"),
    Permissions("权限申请"),
    Terminal("终端初始化"),
    Toolchain("SDK 工具链"),
}

internal data class OnboardingPermission(
    val key: String,
    val title: String,
    val description: String,
    val granted: Boolean,
)

@Composable
fun OnboardingFlow(
    onFinished: () -> Unit,
    darkTheme: Boolean,
    onToggleDarkTheme: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hazeState = rememberHazeState()
    val snackbarHostState = remember { SnackbarHostState() }
    val setupViewModel: OdSdkSetupViewModel = viewModel()
    val treeNodes by setupViewModel.treeNodes.collectAsStateWithLifecycle()
    val treeLoading by setupViewModel.isLoading.collectAsStateWithLifecycle()

    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var permissions by remember { mutableStateOf(readPermissions(context)) }
    var terminalReady by remember { mutableStateOf(isLinuxRootfsReady()) }
    var terminalBusy by remember { mutableStateOf(false) }
    var sdkmanReady by remember { mutableStateOf(false) }
    var javaVersions by remember { mutableStateOf(emptyList<String>()) }
    var sdkmanBusy by remember { mutableStateOf(false) }
    var sdkmanError by remember { mutableStateOf<String?>(null) }
    var finishBusy by remember { mutableStateOf(false) }
    var selectedJdk by rememberSaveable { mutableStateOf("17") }
    var installGit by rememberSaveable { mutableStateOf(false) }
    var installSsh by rememberSaveable { mutableStateOf(false) }
    var nodeRevision by remember { mutableIntStateOf(0) }
    var installRunning by remember { mutableStateOf(false) }
    var installProgress by remember { mutableStateOf(0f) }
    var installLog by remember { mutableStateOf("") }
    var toolchainError by remember { mutableStateOf<String?>(null) }

    fun refreshState() {
        permissions = readPermissions(context)
        terminalReady = isLinuxRootfsReady()
        Environment.init(context)
        sdkmanReady = Environment.SDKMAN_INSTALL_MARKER?.isFile == true
        javaVersions = Environment.SDKMAN_JAVA_VERSIONS_FILE
            ?.takeIf { it.isFile }
            ?.readLines()
            ?.map(String::trim)
            ?.filter { it.matches(Regex("[0-9][A-Za-z0-9._+\\-]*")) }
            ?.distinct()
            .orEmpty()
        sdkmanError = Environment.SDKMAN_INSTALL_ERROR
            ?.takeIf { it.isFile }
            ?.readText()
            ?.trim()
            ?.takeIf(String::isNotEmpty)
        sdkmanBusy = false
    }

    LaunchedEffect(Unit) { refreshState() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { refreshState() }

    fun requestPermission(key: String) {
        when (key) {
            "notifications" -> {
                if (Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    openPermissionSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                }
            }
            "storage" -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                }
            }
            "all_files" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                openPermissionSettings(context, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            }
            "install" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                openPermissionSettings(context, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            }
        }
    }

    fun requestNextPermission() {
        permissions.firstOrNull { !it.granted }?.let { requestPermission(it.key) }
    }

    val visibleNodes = remember(treeNodes, nodeRevision) { treeNodes.toList() }

    fun toggleNode(node: SdkTreeNode) {
        val next = if (node.checkedState == ToggleableState.On) ToggleableState.Off else ToggleableState.On
        if (node.isGroup) node.updateChildrenState(next) else {
            node.checkedState = next
            node.updateParentState()
        }
        setupViewModel.triggerPendingChangesCheck()
        nodeRevision++
    }

    fun expandNode(node: SdkTreeNode) {
        node.isExpanded = !node.isExpanded
        nodeRevision++
    }

    fun installToolchain() {
        if (installRunning) return
        val tasks = setupViewModel.getInstallTasks()
        installRunning = true
        installProgress = 0f
        installLog = "正在准备 JDK $selectedJdk…"
        toolchainError = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Environment.prepareBaseDirectoriesAsync().join() }
                val bootstrapName = "environment-bootstrap-jdk-$selectedJdk"
                EnvironmentBootstrapWorker.enqueue(context, selectedJdk, installGit, installSsh)
                val bootstrapInfo = awaitOnboardingWork(context, bootstrapName)
                check(bootstrapInfo?.state == WorkInfo.State.SUCCEEDED) {
                    bootstrapInfo?.outputData?.getString(EnvironmentBootstrapWorker.KEY_LOG) ?: "JDK bootstrap failed."
                }
                installProgress = if (tasks.isEmpty()) 1f else 1f / (tasks.size + 1)
                for ((index, node) in tasks.withIndex()) {
                    installLog = "正在安装 ${node.name}…"
                    val uniqueId = "${node.componentType}-${node.revision}"
                    EnvironmentInstallWorker.enqueue(
                        context = context,
                        name = node.name,
                        revision = node.revision,
                        url = node.downloadUrl,
                        component = node.componentType,
                        uniqueId = uniqueId,
                    )
                    val info = awaitOnboardingWork(context, "environment-install-$uniqueId")
                    check(info?.state == WorkInfo.State.SUCCEEDED) {
                        info?.outputData?.getString(EnvironmentInstallWorker.KEY_LOG) ?: "安装失败：${node.name}"
                    }
                    installProgress = (index + 2).toFloat() / (tasks.size + 1).toFloat()
                }
                installProgress = 1f
                installLog = "JDK 与所选 Android SDK 组件安装完成。"
                refreshState()
            } catch (error: Throwable) {
                toolchainError = error.message ?: "工具链安装失败"
            } finally {
                installRunning = false
            }
        }
    }

    val step = OnboardingStep.entries[stepIndex]
    ZeroStudioAmbientBackground(hazeState, Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OnboardingHeader(step, stepIndex, OnboardingStep.entries.size) {
                if (stepIndex > 0) stepIndex--
            }
            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboarding-page",
            ) { target ->
                ZeroStudioAdaptiveLayout(
                    compact = {
                        when (target) {
                            OnboardingStep.Welcome -> OnboardingWelcomeScreen(
                                hazeState = hazeState,
                                darkTheme = darkTheme,
                                onToggleDarkTheme = onToggleDarkTheme,
                            )
                            OnboardingStep.Permissions -> OnboardingPermissionsScreen(
                                hazeState = hazeState,
                                permissions = permissions,
                                onRequestPermission = ::requestPermission,
                                onRequestAll = ::requestNextPermission,
                            )
                            OnboardingStep.Terminal -> OnboardingTerminalScreen(
                                hazeState = hazeState,
                                ready = terminalReady,
                                busy = terminalBusy,
                                onInitialize = {
                                    terminalBusy = true
                                    scope.launch {
                                        runCatching {
                                            TerminalRuntimeBootstrap.ensureInitialized(context)
                                            val mode = TerminalSettings.working_Mode
                                            val rootfsReady = mode != WorkingMode.ANDROID && Rootfs.isFilesDownloaded(mode)
                                            launchInternalTerminal(
                                                context,
                                                TerminalCommand(
                                                    shell = "/system/bin/sh",
                                                    args = emptyArray(),
                                                    id = "onboarding-terminal-${System.currentTimeMillis()}",
                                                    workingMode = mode,
                                                    workingDir = context.filesDir.absolutePath,
                                                    rootfsCommand = if (rootfsReady) {
                                                        "printf '\\nZeroStudio terminal environment is ready.\\n'; exec bash -l"
                                                    } else null,
                                                ),
                                            )
                                        }.onFailure { snackbarHostState.showSnackbar(it.message ?: "终端初始化失败") }
                                        terminalBusy = false
                                        refreshState()
                                    }
                                },
                            )
                            OnboardingStep.Toolchain -> OnboardingToolchainScreen(
                                hazeState = hazeState,
                                sdkmanInstalled = sdkmanReady,
                                javaVersions = javaVersions,
                                sdkmanInstalling = sdkmanBusy,
                                sdkmanError = sdkmanError,
                                nodes = visibleNodes,
                                loading = treeLoading,
                                installRunning = installRunning,
                                installProgress = installProgress,
                                installLog = installLog,
                                toolchainError = toolchainError,
                                selectedJdk = selectedJdk,
                                installGit = installGit,
                                installSsh = installSsh,
                                onJdkChange = { selectedJdk = it },
                                onGitChange = { installGit = it },
                                onSshChange = { installSsh = it },
                                onToggleNode = ::toggleNode,
                                onExpandNode = ::expandNode,
                                onInstallToolchain = ::installToolchain,
                                onInstallSdkman = {
                                    val mode = TerminalSettings.working_Mode
                                    if (mode == WorkingMode.ANDROID || !Rootfs.isFilesDownloaded(mode)) {
                                        sdkmanError = "请先完成终端初始化并安装 Linux RootFS。"
                                    } else {
                                        sdkmanBusy = true
                                        sdkmanError = null
                                        launchInternalTerminal(
                                            context,
                                            TerminalCommand(
                                                shell = "/system/bin/sh",
                                                args = emptyArray(),
                                                id = "onboarding-sdkman-${System.currentTimeMillis()}",
                                                workingMode = mode,
                                                workingDir = context.filesDir.absolutePath,
                                                rootfsCommand = sdkmanBootstrapCommand(),
                                            ),
                                        )
                                    }
                                },
                                onInstallJava = { version ->
                                    val mode = TerminalSettings.working_Mode
                                    if (!version.matches(Regex("[0-9][A-Za-z0-9._+\\-]*"))) {
                                        sdkmanError = "无效的 Java 版本标识。"
                                    } else if (mode == WorkingMode.ANDROID || !Rootfs.isFilesDownloaded(mode)) {
                                        sdkmanError = "当前 Linux RootFS 尚未就绪。"
                                    } else {
                                        launchInternalTerminal(
                                            context,
                                            TerminalCommand(
                                                shell = "/system/bin/sh",
                                                args = emptyArray(),
                                                id = "onboarding-java-${version}-${System.currentTimeMillis()}",
                                                workingMode = mode,
                                                workingDir = context.filesDir.absolutePath,
                                                rootfsCommand = "export SDKMAN_DIR=/opt/zerostudio/sdkman && source \"\\$SDKMAN_DIR/bin/sdkman-init.sh\" && sdk i java $version && touch \"\\$SDKMAN_DIR/.java-installed-$version\"",
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.CenterHorizontally))
            OnboardingFooter(
                index = stepIndex,
                canContinue = when (step) {
                    OnboardingStep.Welcome -> true
                    OnboardingStep.Permissions -> permissions.all { it.granted }
                    OnboardingStep.Terminal -> terminalReady
                    OnboardingStep.Toolchain -> true
                },
                busy = finishBusy,
                onContinue = {
                    when (step) {
                        OnboardingStep.Welcome -> stepIndex++
                        OnboardingStep.Permissions -> {
                            refreshState()
                            if (permissions.all { it.granted }) stepIndex++
                        }
                        OnboardingStep.Terminal -> {
                            refreshState()
                            if (terminalReady) stepIndex++
                        }
                        OnboardingStep.Toolchain -> {
                            finishBusy = true
                            scope.launch {
                                val ready = withContext(Dispatchers.IO) {
                                    runCatching { SdkChecker.verifyRequired() }.getOrDefault(false)
                                }
                                finishBusy = false
                                if (ready) onFinished()
                                else snackbarHostState.showSnackbar("工具链尚未完成，请安装并验证 JDK 与 Android SDK。")
                            }
                        }
                    }
                },
            )
        }
    }
}

private suspend fun awaitOnboardingWork(context: Context, uniqueName: String): WorkInfo? =
    WorkManager.getInstance(context.applicationContext)
        .getWorkInfosForUniqueWorkFlow(uniqueName)
        .first { infos -> infos.firstOrNull()?.state?.isFinished == true }
        .firstOrNull()

private fun readPermissions(context: Context): List<OnboardingPermission> = buildList {
    add(OnboardingPermission(
        "notifications",
        "通知权限",
        "展示 Gradle 构建与终端后台任务进度。",
        NotificationManagerCompat.from(context).areNotificationsEnabled(),
    ))
    val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        true
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
    add(OnboardingPermission("storage", "存储", "读写项目源码、依赖缓存与构建产物。", storageGranted))
    val allFilesGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        android.os.Environment.isExternalStorageManager()
    } else storageGranted
    add(OnboardingPermission("all_files", "所有文件访问权限", "支持外部工作区导入与 Git 仓库管理。", allFilesGranted))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        add(OnboardingPermission("install", "安装软件包", "编译完成后直接部署并调试目标 APK。", context.packageManager.canRequestPackageInstalls()))
    }
}

private fun openPermissionSettings(context: Context, action: String) {
    val intent = Intent(action).apply {
        when (action) {
            Settings.ACTION_APP_NOTIFICATION_SETTINGS -> putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES -> data = Uri.parse("package:${context.packageName}")
        }
    }
    runCatching { context.startActivity(intent) }.onFailure {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
    }
}

private fun isLinuxRootfsReady(): Boolean {
    val mode = TerminalSettings.working_Mode
    return mode != WorkingMode.ANDROID && runCatching { Rootfs.isFilesDownloaded(mode) }.getOrDefault(false)
}

private fun sdkmanBootstrapCommand(): String = """
set -Eeuo pipefail
export SDKMAN_DIR=/opt/zerostudio/sdkman
mkdir -p "$SDKMAN_DIR"
rm -f "$SDKMAN_DIR/.zerostudio-install.done" "$SDKMAN_DIR/.zerostudio-install.error"
trap 'echo SDKMAN bootstrap failed > "$SDKMAN_DIR/.zerostudio-install.error"' ERR
if command -v apt-get >/dev/null 2>&1; then
  apt-get update
  DEBIAN_FRONTEND=noninteractive apt-get install -y curl zip unzip ca-certificates bash
elif command -v apk >/dev/null 2>&1; then
  apk add --no-cache curl zip unzip ca-certificates bash
elif command -v pacman >/dev/null 2>&1; then
  pacman -Sy --noconfirm curl zip unzip ca-certificates bash
else
  echo 'Unsupported package manager; install curl, zip, unzip and bash first.' >&2
  exit 127
fi
if [ ! -s "$SDKMAN_DIR/bin/sdkman-init.sh" ]; then
  curl -fsSL "https://get.sdkman.io?ci=true&rcupdate=false" | bash
fi
source "$SDKMAN_DIR/bin/sdkman-init.sh"
sdk list java | tee "$SDKMAN_DIR/java-list.txt" | awk -F'|' '{ gsub(/^[ \\t]+|[ \\t]+$/, "", $(NF)); if ($(NF) ~ /^[0-9][A-Za-z0-9._+-]*$/) print $(NF) }' | sort -u > "$SDKMAN_DIR/java-versions.txt"
test -s "$SDKMAN_DIR/java-versions.txt"
rm -f "$SDKMAN_DIR/.zerostudio-install.error"
touch "$SDKMAN_DIR/.zerostudio-install.done"
""".trimIndent()
