# ZeroStudio AI Agent — Jetpack Compose Material 3 完整正式源码 (Kotlin)

> 本源码严格遵循 **Material 3 (`androidx.compose.material3`)** 与 **Zinc & Amber** 设计令牌，完整实现 **ZeroStudio AI Agent** 作为 Android IDE 嵌入式子面板（Embedded Tool Window）的全部 UI/UX 交互：
> 1. `AiWorkbenchTheme.kt` — Zinc & Amber 语义色彩、`WorkbenchTypography`、`WorkbenchShapes`。
> 2. `AiWorkbenchContract.kt` — MVI 状态机、5 大子面板模型、Agent Mode、Thinking Depth、Review Changes、Providers、Models Tuning、Agent Settings 全量数据结构。
> 3. `AiWorkbenchComponents.kt` — 宿主上下文栏（`Editor` 折叠）、静态子面板头部、Context Inspector ModalBottomSheet、Diff 代码块、Review Changes 批改卡片（含内联 `批改` 输入框）。
> 4. `AiChatSubPanel.kt` — AI Chat 对话时间轴 + 底部复合输入区（Agent Mode 紧邻 Thinking Depth `High · 8k` + `@` 引用条）。
> 5. `AgentsMcpSubPanel.kt` — Worktrees、Canvases、Cloud Agents、`/multitask`、`.cursor/` Hooks 与 MCP/CLI 管理。
> 6. `ProvidersProtocolsSubPanel.kt` — 多供应商切换、协议族映射、Android Keystore 密钥、Prompt Caching、参数剥离、Fallback 与移动网络重试。
> 7. `ModelsTuningSubPanel.kt` — Auto Mode、能力过滤、Temperature / Top-P / Max Output / Thinking Budget / JSON Schema 调参。
> 8. `AgentSettingsSubPanel.kt` — Zero Retention、Allowlist/Denylist、Shadow Workspace、LSP4J + ADB 闭环、RAG 索引、`.cursorignore` 与 `settings.json` 标志。
> 9. `AiWorkbenchHost.kt` — Compact（无抽屉/无 Tab 嵌入式子面板）与 Expanded（四栏大屏工作台）自适应入口。

---

## 1. `AiWorkbenchTheme.kt` — Zinc & Amber Material 3 主题系统

```kotlin
package com.zerostudio.ai.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class WorkbenchExtendedColors(
    val canvas: Color,
    val raised: Color,
    val elevated: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkQuiet: Color,
    val border: Color,
    val amber: Color,
    val onAmber: Color,
    val success: Color,
    val warning: Color,
    val error: Color
)

val DarkWorkbenchColors = WorkbenchExtendedColors(
    canvas = Color(0xFF18181B),
    raised = Color(0xFF202024),
    elevated = Color(0xFF27272A),
    ink = Color(0xFFFAFAFA),
    inkSecondary = Color(0xFFA1A1AA),
    inkQuiet = Color(0xFF71717A),
    border = Color(0xFF3F3F46),
    amber = Color(0xFFD6A24A),
    onAmber = Color(0xFF18181B),
    success = Color(0xFF65A982),
    warning = Color(0xFFD6A24A),
    error = Color(0xFFE07878)
)

val LightWorkbenchColors = WorkbenchExtendedColors(
    canvas = Color(0xFFF4F4F5),
    raised = Color(0xFFFFFFFF),
    elevated = Color(0xFFEDEDEF),
    ink = Color(0xFF18181B),
    inkSecondary = Color(0xFF52525B),
    inkQuiet = Color(0xFF71717A),
    border = Color(0xFFD4D4D8),
    amber = Color(0xFF8A5A12),
    onAmber = Color(0xFFFFFFFF),
    success = Color(0xFF28734A),
    warning = Color(0xFF8A5A12),
    error = Color(0xFFB42318)
)

val LocalWorkbenchColors = staticCompositionLocalOf { DarkWorkbenchColors }

object WorkbenchTokens {
    val SpacingXs = 4.dp
    val SpacingSm = 8.dp
    val SpacingMd = 12.dp
    val SpacingLg = 16.dp
    val SpacingXl = 20.dp
    val Spacing2xl = 24.dp
    val MinTouchTarget = 48.dp
}

val WorkbenchShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),      // compact
    medium = RoundedCornerShape(12.dp),    // standard
    large = RoundedCornerShape(16.dp)      // prominent
)

val WorkbenchTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    // 代码与技术元数据映射至 Monospace
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    )
)

val CodeTextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 20.sp
)

@Composable
fun ZeroStudioAiWorkbenchTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val ext = if (darkTheme) DarkWorkbenchColors else LightWorkbenchColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = ext.amber,
            onPrimary = ext.onAmber,
            background = ext.canvas,
            onBackground = ext.ink,
            surface = ext.raised,
            onSurface = ext.ink,
            surfaceVariant = ext.elevated,
            onSurfaceVariant = ext.inkSecondary,
            outline = ext.border,
            error = ext.error
        )
    } else {
        lightColorScheme(
            primary = ext.amber,
            onPrimary = ext.onAmber,
            background = ext.canvas,
            onBackground = ext.ink,
            surface = ext.raised,
            onSurface = ext.ink,
            surfaceVariant = ext.elevated,
            onSurfaceVariant = ext.inkSecondary,
            outline = ext.border,
            error = ext.error
        )
    }

    CompositionLocalProvider(LocalWorkbenchColors provides ext) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = WorkbenchTypography,
            shapes = WorkbenchShapes,
            content = content
        )
    }
}
```

---

## 2. `AiWorkbenchContract.kt` — 状态模型与 MVI 事件契约

```kotlin
package com.zerostudio.ai.ui.state

enum class AiSubPanel {
    CHAT,
    AGENTS_MCP,
    PROVIDERS,
    MODELS,
    SETTINGS
}

enum class AgentMode(val label: String) {
    AGENT("Agent"),
    PLAN("Plan"),
    ASK("Ask"),
    DEBUG("Debug")
}

enum class ThinkingDepth(val label: String, val budgetTokens: Int) {
    OFF("Off", 0),
    LOW("Low · 2k", 2048),
    MEDIUM("Med · 4k", 4096),
    HIGH("High · 8k", 8192)
}

enum class FileReviewState { PENDING, KEPT, UNDONE }

data class ChangedFileDiff(
    val path: String,
    val fileName: String,
    val addedLines: Int,
    val removedLines: Int,
    val reviewState: FileReviewState = FileReviewState.PENDING
)

data class ProviderProfile(
    val id: String,
    val name: String,
    val statusBadge: String?,
    val isHealthy: Boolean,
    val protocolFamily: String,
    val authMethod: String,
    val baseUrl: String,
    val chatEndpoint: String,
    val modelsEndpoint: String,
    val latencyText: String,
    val promptCaching: Boolean,
    val stripUnsupportedParams: Boolean,
    val fallbackProvider: String,
    val streamMode: String,
    val timeoutMs: String,
    val followSystemProxy: Boolean,
    val proxyAddress: String
)

data class ModelTuningConfig(
    val id: String,
    val displayName: String,
    val providerMeta: String,
    val isDefault: Boolean,
    val isEnabled: Boolean,
    val capabilities: List<String>,
    val assignedRole: String,
    val temperature: String,
    val topP: String,
    val maxOutput: String,
    val thinkingBudget: String,
    val structuredJsonSchema: Boolean,
    val isExpanded: Boolean
)

data class AgentSettingsState(
    val autoRunPolicy: String = "Allowlist Only (Safe)",
    val allowlist: String = "./gradlew test, git",
    val denylist: String = "rm -rf, --force",
    val deleteProtectionAndShadowWorkspace: Boolean = true,
    val remoteControlAndVoiceChat: Boolean = true,
    val iterativeLintAndGradleLoop: Boolean = true,
    val logcatAndDesignModePicker: Boolean = true,
    val codebaseRagMultiRoot: Boolean = true,
    val cursorRulesHooksMemories: Boolean = true,
    val ignoreRules: String = "local.properties, *.jks, .env | index-ignore: build/",
    val diffReviewMode: String = "Unified Inline",
    val maxCheckpoints: String = "20",
    val tabPartialAcceptsAndAutoSave: Boolean = true,
    val http11CompatibilityMode: Boolean = false
)

data class AiWorkbenchUiState(
    val activeSubPanel: AiSubPanel = AiSubPanel.CHAT,
    val darkTheme: Boolean = true,
    val hostFileContext: String = "MainActivity.kt :42 · Worktree: feat...",
    val activeModelId: String = "claude-3.7",
    val activeTemperature: String = "0.2",
    val contextTokensUsed: String = "8.4k",
    val contextTokensLimit: String = "200k",
    val agentMode: AgentMode = AgentMode.AGENT,
    val thinkingDepth: ThinkingDepth = ThinkingDepth.HIGH,
    val promptInput: String = "",
    val reviewFeedbackInput: String = "",
    val changedFiles: List<ChangedFileDiff> = defaultChangedFiles(),
    val showContextSheet: Boolean = false,
    val showInspectorInExpanded: Boolean = true,
    val activeProviderId: String = "anthropic",
    val providers: List<ProviderProfile> = defaultProviders(),
    val modelFilter: String = "Auto Mode",
    val modelSearchQuery: String = "",
    val models: List<ModelTuningConfig> = defaultModels(),
    val settings: AgentSettingsState = AgentSettingsState()
)

sealed interface AiWorkbenchAction {
    data object CollapseToEditor : AiWorkbenchAction
    data object ToggleTheme : AiWorkbenchAction
    data class SetContextSheetVisible(val visible: Boolean) : AiWorkbenchAction
    data object ToggleExpandedInspector : AiWorkbenchAction
    data class SelectAgentMode(val mode: AgentMode) : AiWorkbenchAction
    data class SelectThinkingDepth(val depth: ThinkingDepth) : AiWorkbenchAction
    data class UpdatePromptInput(val text: String) : AiWorkbenchAction
    data class AppendContextChip(val chip: String) : AiWorkbenchAction
    data object SendPrompt : AiWorkbenchAction
    data class UpdateReviewFeedback(val text: String) : AiWorkbenchAction
    data object SubmitReviewFeedback : AiWorkbenchAction
    data object AcceptAllChanges : AiWorkbenchAction
    data object RejectAllChanges : AiWorkbenchAction
    data object TriggerAiCommit : AiWorkbenchAction
    data class KeepFile(val path: String) : AiWorkbenchAction
    data class UndoFile(val path: String) : AiWorkbenchAction
    data class SelectProvider(val providerId: String) : AiWorkbenchAction
    data class UpdateModelFilter(val filter: String) : AiWorkbenchAction
    data class UpdateModelSearch(val query: String) : AiWorkbenchAction
    data class ToggleModelEnabled(val modelId: String) : AiWorkbenchAction
    data class UpdateSettings(val transform: (AgentSettingsState) -> AgentSettingsState) : AiWorkbenchAction
}

private fun defaultChangedFiles() = listOf(
    ChangedFileDiff("app/MainActivity.kt", "MainActivity.kt", 14, 3),
    ChangedFileDiff("app/build.gradle.kts", "build.gradle.kts", 6, 0),
    ChangedFileDiff("ui/Theme.kt", "Theme.kt", 11, 4)
)

private fun defaultProviders() = listOf(
    ProviderProfile(
        id = "anthropic",
        name = "Anthropic",
        statusBadge = null,
        isHealthy = true,
        protocolFamily = "Anthropic Messages v1",
        authMethod = "x-api-key Header",
        baseUrl = "https://api.anthropic.com",
        chatEndpoint = "/v1/messages",
        modelsEndpoint = "/v1/models",
        latencyText = "Messages v1 · 142ms · 6 models",
        promptCaching = true,
        stripUnsupportedParams = true,
        fallbackProvider = "Google Gemini (gemini-2.5-pro)",
        streamMode = "SSE (HTTP/2)",
        timeoutMs = "60000",
        followSystemProxy = true,
        proxyAddress = "127.0.0.1:7890 · TLS Verify"
    ),
    ProviderProfile(
        id = "gemini",
        name = "Gemini",
        statusBadge = null,
        isHealthy = true,
        protocolFamily = "Gemini GenerateContent",
        authMethod = "x-goog-api-key",
        baseUrl = "https://generativelanguage.googleapis.com",
        chatEndpoint = "/v1beta/models",
        modelsEndpoint = "/v1beta/models",
        latencyText = "GenerateContent · 118ms · 4 models",
        promptCaching = true,
        stripUnsupportedParams = false,
        fallbackProvider = "Anthropic (claude-3.7-sonnet)",
        streamMode = "SSE (HTTP/2)",
        timeoutMs = "60000",
        followSystemProxy = true,
        proxyAddress = "127.0.0.1:7890 · TLS Verify"
    ),
    ProviderProfile(
        id = "vllm",
        name = "vLLM (401)",
        statusBadge = "401",
        isHealthy = false,
        protocolFamily = "OpenAI-Compatible",
        authMethod = "Bearer Token",
        baseUrl = "http://192.168.1.40:8000",
        chatEndpoint = "/v1/chat/completions",
        modelsEndpoint = "/v1/models",
        latencyText = "HTTP 401 Unauthorized",
        promptCaching = false,
        stripUnsupportedParams = true,
        fallbackProvider = "Anthropic (claude-3.7-sonnet)",
        streamMode = "SSE (HTTP/1.1)",
        timeoutMs = "30000",
        followSystemProxy = false,
        proxyAddress = "Direct LAN"
    )
)

private fun defaultModels() = listOf(
    ModelTuningConfig(
        id = "claude-3.7-sonnet",
        displayName = "Claude 3.7 Sonnet",
        providerMeta = "Anthropic · 200k ctx · 64k out",
        isDefault = true,
        isEnabled = true,
        capabilities = listOf("Tool Calling", "Reasoning", "Vision"),
        assignedRole = "Default Agent / Chat",
        temperature = "0.2",
        topP = "0.95",
        maxOutput = "16384",
        thinkingBudget = "8192",
        structuredJsonSchema = false,
        isExpanded = true
    ),
    ModelTuningConfig(
        id = "gemini-2.5-pro",
        displayName = "Gemini 2.5 Pro",
        providerMeta = "Google · 1M ctx · Multimodal",
        isDefault = false,
        isEnabled = true,
        capabilities = listOf("Tool Calling", "Vision / Video", "JSON Schema"),
        assignedRole = "Codebase RAG / Long Context",
        temperature = "0.2",
        topP = "0.95",
        maxOutput = "32768",
        thinkingBudget = "8192",
        structuredJsonSchema = true,
        isExpanded = false
    ),
    ModelTuningConfig(
        id = "deepseek-r1",
        displayName = "DeepSeek R1",
        providerMeta = "Custom Gateway · 128k ctx",
        isDefault = false,
        isEnabled = true,
        capabilities = listOf("Deep Reasoning", "Streaming"),
        assignedRole = "Architecture & Plan Mode",
        temperature = "0.6",
        topP = "0.95",
        maxOutput = "8192",
        thinkingBudget = "16384",
        structuredJsonSchema = false,
        isExpanded = false
    )
)
```

---

## 3. `AiWorkbenchComponents.kt` — 宿主上下文栏、静态子面板头与通用组件

```kotlin
package com.zerostudio.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerostudio.ai.ui.state.ChangedFileDiff
import com.zerostudio.ai.ui.state.FileReviewState
import com.zerostudio.ai.ui.theme.CodeTextStyle
import com.zerostudio.ai.ui.theme.LocalWorkbenchColors

/**
 * 宿主 IDE 顶部上下文条：展示当前编辑器文件与 Worktree，提供折叠回编辑器的按钮
 */
@Composable
fun IdeHostContextBar(
    hostContextText: String,
    onCollapseToEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalWorkbenchColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ext.raised)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(ext.amber)
            )
            Text(
                text = hostContextText,
                style = MaterialTheme.typography.labelSmall,
                color = ext.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            onClick = onCollapseToEditor,
            shape = RoundedCornerShape(8.dp),
            color = ext.elevated,
            border = BorderStroke(1.dp, ext.border)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "收起回编辑器",
                    tint = ext.inkSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Editor",
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.ink
                )
            }
        }
    }
}

/**
 * 静态子面板头部：无侧滑抽屉，无顶部面板切换器
 */
@Composable
fun StaticSubPanelHeader(
    title: String,
    subtitle: String,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    trailingAction: @Composable (() -> Unit)? = null
) {
    val ext = LocalWorkbenchColors.current
    Column(modifier = Modifier.fillMaxWidth().background(ext.canvas)) {
        HorizontalDivider(color = ext.border, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = ext.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = ext.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                trailingAction?.invoke()
                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (darkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "切换主题",
                        tint = ext.inkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = ext.border, thickness = 1.dp)
    }
}

/**
 * Review Changes (N) 批改卡片：支持 AI Commit / Accept / Reject、单文件 Keep / Undo 与内联批改意见输入
 */
@Composable
fun ReviewChangesCard(
    files: List<ChangedFileDiff>,
    feedbackInput: String,
    onFeedbackChange: (String) -> Unit,
    onSubmitFeedback: () -> Unit,
    onAiCommit: () -> Unit,
    onAcceptAll: () -> Unit,
    onRejectAll: () -> Unit,
    onKeepFile: (String) -> Unit,
    onUndoFile: (String) -> Unit
) {
    val ext = LocalWorkbenchColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ext.raised,
        border = BorderStroke(1.dp, ext.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Review Changes (${files.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = ext.ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactActionChip("AI Commit", ext.elevated, ext.ink, ext.border, onAiCommit)
                    CompactActionChip("Accept", ext.amber, ext.onAmber, ext.amber, onAcceptAll)
                    CompactActionChip("Reject", ext.elevated, ext.inkSecondary, ext.border, onRejectAll)
                }
            }
            HorizontalDivider(color = ext.border, thickness = 1.dp)

            files.forEach { file ->
                val isUndone = file.reviewState == FileReviewState.UNDONE
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = file.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUndone) ext.inkQuiet else ext.ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("+${file.addedLines}", style = MaterialTheme.typography.labelSmall, color = ext.success)
                        Text("-${file.removedLines}", style = MaterialTheme.typography.labelSmall, color = ext.error)
                        Text(
                            text = "Keep",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.success,
                            modifier = Modifier.clickable { onKeepFile(file.path) }
                        )
                        Text(
                            text = "Undo",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.error,
                            modifier = Modifier.clickable { onUndoFile(file.path) }
                        )
                    }
                }
            }

            // 内联批改意见输入框
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = feedbackInput,
                    onValueChange = onFeedbackChange,
                    placeholder = {
                        Text(
                            text = "输入批改意见，如：改用 StateFlow...",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.inkSecondary
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = ext.ink),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ext.amber,
                        unfocusedBorderColor = ext.border,
                        focusedContainerColor = ext.canvas,
                        unfocusedContainerColor = ext.canvas
                    )
                )
                CompactActionChip("批改", ext.elevated, ext.amber, ext.amber.copy(alpha = 0.6f), onSubmitFeedback)
            }
        }
    }
}

@Composable
fun CompactActionChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            maxLines = 1
        )
    }
}

@Composable
fun InlineDiffCodeBlock(
    title: String,
    diffLines: List<Pair<Char, String>>,
    onCopy: () -> Unit
) {
    val ext = LocalWorkbenchColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ext.raised,
        border = BorderStroke(1.dp, ext.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ext.elevated)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelSmall, color = ext.inkSecondary)
                Text(
                    text = "Copy",
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.amber,
                    modifier = Modifier.clickable(onClick = onCopy)
                )
            }
            HorizontalDivider(color = ext.border, thickness = 1.dp)
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                diffLines.forEach { (prefix, line) ->
                    val lineColor = when (prefix) {
                        '+' -> ext.success
                        '-' -> ext.error
                        else -> ext.ink
                    }
                    Text(text = "$prefix $line", style = CodeTextStyle, color = lineColor)
                }
            }
        }
    }
}
```

---

## 4. `AiChatSubPanel.kt` — 对话时间轴与复合输入区（Agent Mode 紧邻 Thinking Depth）

```kotlin
package com.zerostudio.ai.ui.panels

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.ai.ui.components.*
import com.zerostudio.ai.ui.state.*
import com.zerostudio.ai.ui.theme.LocalWorkbenchColors

@Composable
fun AiChatSubPanel(
    state: AiWorkbenchUiState,
    onAction: (AiWorkbenchAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalWorkbenchColors.current

    Column(modifier = modifier.fillMaxSize().background(ext.canvas)) {
        IdeHostContextBar(
            hostContextText = state.hostFileContext,
            onCollapseToEditor = { onAction(AiWorkbenchAction.CollapseToEditor) }
        )
        StaticSubPanelHeader(
            title = "AI Chat",
            subtitle = "${state.activeModelId} · T=${state.activeTemperature}",
            darkTheme = state.darkTheme,
            onToggleTheme = { onAction(AiWorkbenchAction.ToggleTheme) },
            trailingAction = {
                Surface(
                    onClick = { onAction(AiWorkbenchAction.SetContextSheetVisible(true)) },
                    shape = RoundedCornerShape(8.dp),
                    color = ext.elevated,
                    border = BorderStroke(1.dp, ext.border)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Outlined.Layers, contentDescription = null, tint = ext.amber, modifier = Modifier.size(14.dp))
                        Text(state.contextTokensUsed, style = MaterialTheme.typography.labelSmall, color = ext.ink)
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                // 用户消息 + Checkpoint
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.raised,
                        border = BorderStroke(1.dp, ext.border)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CompactActionChip("@MainActivity.kt", ext.elevated, ext.inkSecondary, ext.border) {}
                                CompactActionChip("@LSP (2)", ext.elevated, ext.inkSecondary, ext.border) {}
                            }
                            Text(
                                text = "分析启动白屏原因并修复 Splash 过渡。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.ink
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Checkpoint #2", style = MaterialTheme.typography.labelSmall, color = ext.inkSecondary)
                        Text("Restore", style = MaterialTheme.typography.labelMedium, color = ext.amber)
                        Text("Fork", style = MaterialTheme.typography.labelMedium, color = ext.inkSecondary)
                    }
                }
            }

            item {
                // Agent 回复 + Diff + Review Changes 批改面板
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${state.activeModelId} · 1.4k tok", style = MaterialTheme.typography.labelSmall, color = ext.inkSecondary)
                        Text("Waiting Review", style = MaterialTheme.typography.labelMedium, color = ext.amber)
                    }
                    Text(
                        text = "需在 setContent 前调用 installSplashScreen()：",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.ink
                    )
                    InlineDiffCodeBlock(
                        title = "MainActivity.kt · Diff",
                        diffLines = listOf(
                            '-' to "super.onCreate(savedInstanceState)",
                            '+' to "val splash = installSplashScreen()",
                            '+' to "super.onCreate(savedInstanceState)",
                            '+' to "enableEdgeToEdge()"
                        ),
                        onCopy = {}
                    )
                    ReviewChangesCard(
                        files = state.changedFiles,
                        feedbackInput = state.reviewFeedbackInput,
                        onFeedbackChange = { onAction(AiWorkbenchAction.UpdateReviewFeedback(it)) },
                        onSubmitFeedback = { onAction(AiWorkbenchAction.SubmitReviewFeedback) },
                        onAiCommit = { onAction(AiWorkbenchAction.TriggerAiCommit) },
                        onAcceptAll = { onAction(AiWorkbenchAction.AcceptAllChanges) },
                        onRejectAll = { onAction(AiWorkbenchAction.RejectAllChanges) },
                        onKeepFile = { onAction(AiWorkbenchAction.KeepFile(it)) },
                        onUndoFile = { onAction(AiWorkbenchAction.UndoFile(it)) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf("Copy", "Regenerate", "Canvases", "Run Gradle").forEach { action ->
                            Text(action, style = MaterialTheme.typography.labelMedium, color = ext.inkSecondary)
                        }
                    }
                }
            }
        }

        // 底部复合输入区（Composer）
        CompositeIdeComposer(state = state, onAction = onAction)
    }
}

@Composable
private fun CompositeIdeComposer(
    state: AiWorkbenchUiState,
    onAction: (AiWorkbenchAction) -> Unit
) {
    val ext = LocalWorkbenchColors.current
    var modeMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ext.canvas)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(color = ext.border, thickness = 1.dp)
        // @ 引用快捷条
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("@Files" to false, "@Past Chats" to false, "@Linter (2)" to true, "@Docs" to false, "@Git" to false)
                .forEach { (chip, isAlert) ->
                    CompactActionChip(
                        label = chip,
                        containerColor = ext.elevated,
                        contentColor = if (isAlert) ext.error else ext.inkSecondary,
                        borderColor = if (isAlert) ext.error.copy(alpha = 0.5f) else ext.border,
                        onClick = { onAction(AiWorkbenchAction.AppendContextChip(chip)) }
                    )
                }
        }

        // 输入容器
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ext.raised,
            border = BorderStroke(1.dp, ext.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = state.promptInput,
                    onValueChange = { onAction(AiWorkbenchAction.UpdatePromptInput(it)) },
                    placeholder = {
                        Text(
                            text = "Ask Agent... @file, @linter, /multitask, /automate",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.inkSecondary
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ext.ink),
                    maxLines = 4,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = ext.raised,
                        unfocusedContainerColor = ext.raised,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // 底部控制行：智能体模式紧邻思考深度
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box {
                            CompactActionChip(
                                label = state.agentMode.label,
                                containerColor = ext.elevated,
                                contentColor = ext.amber,
                                borderColor = ext.amber.copy(alpha = 0.6f),
                                onClick = { modeMenuExpanded = true }
                            )
                            DropdownMenu(
                                expanded = modeMenuExpanded,
                                onDismissRequest = { modeMenuExpanded = false }
                            ) {
                                AgentMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.label) },
                                        onClick = {
                                            onAction(AiWorkbenchAction.SelectAgentMode(mode))
                                            modeMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        CompactActionChip(
                            label = state.thinkingDepth.label,
                            containerColor = ext.elevated,
                            contentColor = ext.ink,
                            borderColor = ext.border,
                            onClick = {
                                val next = ThinkingDepth.entries[(state.thinkingDepth.ordinal + 1) % ThinkingDepth.entries.size]
                                onAction(AiWorkbenchAction.SelectThinkingDepth(next))
                            }
                        )

                        IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Mic, contentDescription = "语音指令", tint = ext.amber, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {}, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.AttachFile, contentDescription = "附件", tint = ext.inkSecondary, modifier = Modifier.size(18.dp))
                        }
                    }

                    Button(
                        onClick = { onAction(AiWorkbenchAction.SendPrompt) },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.amber, contentColor = ext.onAmber),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text("Send", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
```

---

## 5. `AgentsMcpSubPanel.kt`、`ProvidersProtocolsSubPanel.kt`、`ModelsTuningSubPanel.kt`、`AgentSettingsSubPanel.kt`

```kotlin
package com.zerostudio.ai.ui.panels

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.ai.ui.components.*
import com.zerostudio.ai.ui.state.*
import com.zerostudio.ai.ui.theme.LocalWorkbenchColors

@Composable
fun AgentsMcpSubPanel(state: AiWorkbenchUiState, onAction: (AiWorkbenchAction) -> Unit) {
    val ext = LocalWorkbenchColors.current
    Column(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
        IdeHostContextBar("MainActivity.kt :42 · ZeroStudio IDE", { onAction(AiWorkbenchAction.CollapseToEditor) })
        StaticSubPanelHeader(
            title = "Agents & MCP",
            subtitle = "4 MCP · Worktrees · Hooks",
            darkTheme = state.darkTheme,
            onToggleTheme = { onAction(AiWorkbenchAction.ToggleTheme) },
            trailingAction = { CompactActionChip("+ MCP", ext.amber, ext.onAmber, ext.amber) {} }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard("Worktrees, Canvases & Cloud", "Multi-root (2)") {
                    InfoRow("Worktree #1 (feat/splash)", "Isolated branch · 2 Repos · 1-Click Merge", "Step 3/4", ext.amber)
                    InfoRow("Cloud & Multiplayer Agents", "Slack @Cursor · Self-Hosted / E2B / Vercel", "Live Apps", ext.success)
                    InfoRow("Canvases & Compose Design", "Architecture Graph · UI Picker", "Enabled", ext.inkSecondary)
                }
            }
            item {
                SectionCard("Skills, /Commands & Hooks", ".cursor/") {
                    InfoRow("/multitask & /automate", "Async Subagents · Cron & Computer Use", "On", ext.amber)
                    InfoRow("/fix-crash & /summarize", "Logcat + LSP quick-fix · Compact", "On", ext.amber)
                    InfoRow("hooks.json · rules/*.mdc", "environment.json", "On", ext.success)
                }
            }
            item {
                SectionCard("MCP, Origin Bots & CLI", "4 Active") {
                    InfoRow("android-adb-mcp · gradle-mcp", "Local Android toolchain", "stdio · 10", ext.success)
                    InfoRow("github-mcp · context7-docs", "Remote docs & PR context", "SSE/HTTP", ext.amber)
                    InfoRow("Bugbot · Security Rollouts", "Automated PR & diff audit", "PR Audit", ext.amber)
                    InfoRow("cursor-agent CLI · TS/Py SDK", "Headless automation runner", "Headless", ext.success)
                }
            }
        }
    }
}

@Composable
fun ProvidersProtocolsSubPanel(state: AiWorkbenchUiState, onAction: (AiWorkbenchAction) -> Unit) {
    val ext = LocalWorkbenchColors.current
    val active = state.providers.firstOrNull { it.id == state.activeProviderId } ?: state.providers.first()

    Column(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
        IdeHostContextBar("ZeroStudio IDE · 4 Providers · Keystore", { onAction(AiWorkbenchAction.CollapseToEditor) })
        StaticSubPanelHeader(
            title = "Providers & Protocols",
            subtitle = "Keystore Encrypted · 4 Active",
            darkTheme = state.darkTheme,
            onToggleTheme = { onAction(AiWorkbenchAction.ToggleTheme) },
            trailingAction = { CompactActionChip("+ Custom", ext.amber, ext.onAmber, ext.amber) {} }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.providers.forEach { p ->
                        val selected = p.id == active.id
                        CompactActionChip(
                            label = p.name,
                            containerColor = if (selected) ext.raised else ext.elevated,
                            contentColor = if (!p.isHealthy) ext.error else ext.ink,
                            borderColor = when {
                                !p.isHealthy -> ext.error
                                selected -> ext.amber
                                else -> ext.border
                            },
                            onClick = { onAction(AiWorkbenchAction.SelectProvider(p.id)) }
                        )
                    }
                }
            }
            item {
                SectionCard("${active.name} Production", active.latencyText) {
                    KeyValueField("Protocol Family", active.protocolFamily)
                    KeyValueField("Auth Method", active.authMethod)
                    KeyValueField("API Base URL", active.baseUrl)
                    KeyValueField("Endpoints", "${active.chatEndpoint}  |  ${active.modelsEndpoint}")
                    KeyValueField("API Key (Android Keystore)", "••••••••••••••••••••••••")
                }
            }
            item {
                SectionCard("API Mapping & Fallback", "Adapter") {
                    InfoRow("Prompt Caching (Ephemeral)", "Inject cache_control for system & AGENTS.md", if (active.promptCaching) "On" else "Off", ext.amber)
                    InfoRow("Strip Unsupported Params", "Auto-omit temperature for o3 / R1", if (active.stripUnsupportedParams) "On" else "Off", ext.amber)
                    KeyValueField("Fallback Provider on 429 / 5xx", active.fallbackProvider)
                }
            }
            item {
                SectionCard("Mobile Network & Retry", active.streamMode) {
                    KeyValueField("Timeout (ms) & Proxy", "${active.timeoutMs}ms · ${active.proxyAddress}")
                    Button(
                        onClick = {},
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ext.amber, contentColor = ext.onAmber),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save & Sync Models", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun ModelsTuningSubPanel(state: AiWorkbenchUiState, onAction: (AiWorkbenchAction) -> Unit) {
    val ext = LocalWorkbenchColors.current
    Column(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
        IdeHostContextBar("ZeroStudio IDE · 18 Verified Models", { onAction(AiWorkbenchAction.CollapseToEditor) })
        StaticSubPanelHeader(
            title = "Models & Tuning",
            subtitle = "18 Verified · Auto Mode On",
            darkTheme = state.darkTheme,
            onToggleTheme = { onAction(AiWorkbenchAction.ToggleTheme) },
            trailingAction = { CompactActionChip("Sync", ext.elevated, ext.ink, ext.border) {} }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Auto Mode", "All (18)", "Tool-Use", "Reasoning").forEach { filter ->
                        val selected = state.modelFilter == filter
                        CompactActionChip(
                            label = filter,
                            containerColor = if (selected) ext.raised else ext.elevated,
                            contentColor = if (selected) ext.amber else ext.inkSecondary,
                            borderColor = if (selected) ext.amber else ext.border,
                            onClick = { onAction(AiWorkbenchAction.UpdateModelFilter(filter)) }
                        )
                    }
                }
            }
            items(state.models, key = { it.id }) { model ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.raised,
                    border = BorderStroke(1.dp, if (model.isDefault) ext.amber else ext.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(model.displayName, style = MaterialTheme.typography.titleMedium, color = ext.ink)
                                Text(model.providerMeta, style = MaterialTheme.typography.labelSmall, color = ext.inkSecondary)
                            }
                            Checkbox(
                                checked = model.isEnabled,
                                onCheckedChange = { onAction(AiWorkbenchAction.ToggleModelEnabled(model.id)) }
                            )
                        }
                        if (model.isExpanded) {
                            KeyValueField("Assigned Role", model.assignedRole)
                            KeyValueField("Temperature / Top-P", "${model.temperature}  ·  ${model.topP}")
                            KeyValueField("Max Output / Thinking Budget", "${model.maxOutput}  ·  ${model.thinkingBudget}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgentSettingsSubPanel(state: AiWorkbenchUiState, onAction: (AiWorkbenchAction) -> Unit) {
    val ext = LocalWorkbenchColors.current
    val s = state.settings
    Column(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
        IdeHostContextBar("ZeroStudio IDE · Sandbox · .cursor/", { onAction(AiWorkbenchAction.CollapseToEditor) })
        StaticSubPanelHeader(
            title = "Agent Settings",
            subtitle = "Privacy · Allowlist · .cursor/",
            darkTheme = state.darkTheme,
            onToggleTheme = { onAction(AiWorkbenchAction.ToggleTheme) },
            trailingAction = { CompactActionChip("settings.json", ext.elevated, ext.ink, ext.border) {} }
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard("Privacy & Agent Guardrails", "Zero Retention") {
                    KeyValueField("Auto-Run / Yolo Policy", s.autoRunPolicy)
                    KeyValueField("Allowlist | Denylist", "${s.allowlist}  |  ${s.denylist}")
                    SettingToggleRow("Delete File Protection & Shadow Workspace", s.deleteProtectionAndShadowWorkspace) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(deleteProtectionAndShadowWorkspace = it) })
                    }
                    SettingToggleRow("Remote Control (iOS) & Voice Chat", s.remoteControlAndVoiceChat) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(remoteControlAndVoiceChat = it) })
                    }
                }
            }
            item {
                SectionCard("Android & Gradle Toolchain", "LSP4J + ADB") {
                    SettingToggleRow("Iterative Lint & Gradle Loop", s.iterativeLintAndGradleLoop) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(iterativeLintAndGradleLoop = it) })
                    }
                    SettingToggleRow("Logcat & Design Mode Picker", s.logcatAndDesignModePicker) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(logcatAndDesignModePicker = it) })
                    }
                }
            }
            item {
                SectionCard("Indexing, @Docs & Memories", "+ Add Doc") {
                    SettingToggleRow("Codebase RAG + Multi-root (1,240 files)", s.codebaseRagMultiRoot) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(codebaseRagMultiRoot = it) })
                    }
                    SettingToggleRow(".cursor/ Rules, Hooks & Memories", s.cursorRulesHooksMemories) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(cursorRulesHooksMemories = it) })
                    }
                    KeyValueField(".cursorignore vs .cursorindexingignore", s.ignoreRules)
                }
            }
            item {
                SectionCard("Tab, Network & JSON Flags", "Diagnostics") {
                    KeyValueField("Diff Review Mode & Checkpoints", "${s.diffReviewMode} · ${s.maxCheckpoints}")
                    SettingToggleRow("Tab Partial Accepts & Auto-Save", s.tabPartialAcceptsAndAutoSave) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(tabPartialAcceptsAndAutoSave = it) })
                    }
                    SettingToggleRow("HTTP/1.1 Compatibility Mode", s.http11CompatibilityMode) {
                        onAction(AiWorkbenchAction.UpdateSettings { cur -> cur.copy(http11CompatibilityMode = it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, badge: String, content: @Composable ColumnScope.() -> Unit) {
    val ext = LocalWorkbenchColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ext.raised,
        border = BorderStroke(1.dp, ext.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = ext.ink)
                Text(badge, style = MaterialTheme.typography.labelSmall, color = ext.amber)
            }
            content()
        }
    }
}

@Composable
private fun InfoRow(title: String, subtitle: String, tag: String, tagColor: androidx.compose.ui.graphics.Color) {
    val ext = LocalWorkbenchColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = ext.ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ext.inkSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Text(tag, style = MaterialTheme.typography.labelSmall, color = tagColor)
    }
}

@Composable
private fun KeyValueField(label: String, value: String) {
    val ext = LocalWorkbenchColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = ext.inkSecondary)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = ext.canvas,
            border = BorderStroke(1.dp, ext.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = ext.ink,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val ext = LocalWorkbenchColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = ext.ink, modifier = Modifier.weight(1f))
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
    }
}
```

---

## 6. `AiWorkbenchHost.kt` — 自适应宿主入口（Compact 嵌入式子面板 / Expanded 四栏工作台）

```kotlin
package com.zerostudio.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.ai.ui.panels.*
import com.zerostudio.ai.ui.state.*
import com.zerostudio.ai.ui.theme.LocalWorkbenchColors
import com.zerostudio.ai.ui.theme.ZeroStudioAiWorkbenchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiWorkbenchHost(
    state: AiWorkbenchUiState,
    isExpandedScreen: Boolean,
    onAction: (AiWorkbenchAction) -> Unit
) {
    ZeroStudioAiWorkbenchTheme(darkTheme = state.darkTheme) {
        val ext = LocalWorkbenchColors.current

        if (!isExpandedScreen) {
            // Compact 竖屏手机：纯嵌入式 IDE 子面板，无侧滑抽屉，无顶部 Tab
            Box(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
                SubPanelRouter(state = state, onAction = onAction)

                if (state.showContextSheet) {
                    ModalBottomSheet(
                        onDismissRequest = { onAction(AiWorkbenchAction.SetContextSheetVisible(false)) },
                        containerColor = ext.raised
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Context Inspector (${state.contextTokensUsed} / ${state.contextTokensLimit})", style = MaterialTheme.typography.titleMedium, color = ext.ink)
                            Text("• MainActivity.kt (Active)", style = MaterialTheme.typography.bodyMedium, color = ext.inkSecondary)
                            Text("• AGENTS.md (Project Rules)", style = MaterialTheme.typography.bodyMedium, color = ext.inkSecondary)
                            Text("• LSP4J Diagnostics (2 warnings)", style = MaterialTheme.typography.bodyMedium, color = ext.amber)
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
            }
        } else {
            // Expanded 平板/大屏：保留多栏工程工作台
            Row(modifier = Modifier.fillMaxSize().background(ext.canvas)) {
                Box(modifier = Modifier.weight(1f)) {
                    SubPanelRouter(state = state, onAction = onAction)
                }
                if (state.showInspectorInExpanded) {
                    VerticalDivider(color = ext.border, thickness = 1.dp)
                    Column(
                        modifier = Modifier.width(320.dp).fillMaxHeight().background(ext.raised).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Context Inspector", style = MaterialTheme.typography.titleMedium, color = ext.ink)
                        Text("Budget: ${state.contextTokensUsed} / ${state.contextTokensLimit}", style = MaterialTheme.typography.labelSmall, color = ext.amber)
                        Text("AGENTS.md · .cursor/rules/*.mdc", style = MaterialTheme.typography.bodySmall, color = ext.inkSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubPanelRouter(
    state: AiWorkbenchUiState,
    onAction: (AiWorkbenchAction) -> Unit
) {
    when (state.activeSubPanel) {
        AiSubPanel.CHAT -> AiChatSubPanel(state, onAction)
        AiSubPanel.AGENTS_MCP -> AgentsMcpSubPanel(state, onAction)
        AiSubPanel.PROVIDERS -> ProvidersProtocolsSubPanel(state, onAction)
        AiSubPanel.MODELS -> ModelsTuningSubPanel(state, onAction)
        AiSubPanel.SETTINGS -> AgentSettingsSubPanel(state, onAction)
    }
}
```

---

## 7. `AiWorkbenchMotion.kt` — Material 3 动效曲线、状态动画与触觉反馈

```kotlin
package com.zerostudio.ai.ui.motion

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import com.zerostudio.ai.ui.state.AiSubPanel
import com.zerostudio.ai.ui.theme.LocalWorkbenchColors

object WorkbenchMotionTokens {
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    const val EnterDurationMs = 300
    const val ExitDurationMs = 200
    const val ColorTransitionMs = 220

    val ExpandableSpring = spring<androidx.compose.ui.unit.IntSize>(
        stiffness = Spring.StiffnessMediumLow,
        dampingRatio = Spring.DampingRatioNoBouncy
    )
}

/**
 * 嵌入式子面板相对宿主 IDE 的展开/收起过渡容器
 */
@Composable
fun EmbeddedPanelTransitionContainer(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(
            animationSpec = tween(
                durationMillis = WorkbenchMotionTokens.EnterDurationMs,
                easing = WorkbenchMotionTokens.EmphasizedDecelerate
            ),
            initialOffsetX = { fullWidth -> fullWidth / 3 }
        ) + fadeIn(tween(220)),
        exit = slideOutHorizontally(
            animationSpec = tween(
                durationMillis = WorkbenchMotionTokens.ExitDurationMs,
                easing = WorkbenchMotionTokens.EmphasizedAccelerate
            ),
            targetOffsetX = { fullWidth -> fullWidth / 3 }
        ) + fadeOut(tween(150))
    ) {
        content()
    }
}

/**
 * 子面板内容切换动画（由宿主 IDE 工具栏驱动切换时触发）
 */
@Composable
fun SubPanelAnimatedContent(
    targetPanel: AiSubPanel,
    content: @Composable (AiSubPanel) -> Unit
) {
    AnimatedContent(
        targetState = targetPanel,
        transitionSpec = {
            (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 20 })
                .togetherWith(fadeOut(tween(140)))
        },
        label = "SubPanelSwitch"
    ) { panel ->
        content(panel)
    }
}

/**
 * Agent 思考与流式输出呼吸指示器 + 顶部 2dp 琥珀色进度条
 */
@Composable
fun AgentStreamingIndicator(
    isStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val ext = LocalWorkbenchColors.current
    if (!isStreaming) return

    val infiniteTransition = rememberInfiniteTransition(label = "AgentPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseAlpha"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = ext.amber,
            trackColor = ext.border
        )
        Box(
            modifier = Modifier
                .padding(top = 6.dp, start = 12.dp)
                .size(8.dp)
                .alpha(pulseAlpha)
                .clip(CircleShape)
                .background(ext.amber)
        )
    }
}

/**
 * 主题切换与状态颜色平滑插值辅助函数
 */
@Composable
fun animateWorkbenchColor(targetColor: Color): Color {
    val animated by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(
            durationMillis = WorkbenchMotionTokens.ColorTransitionMs,
            easing = FastOutSlowInEasing
        ),
        label = "WorkbenchColor"
    )
    return animated
}

/**
 * 分级触觉反馈辅助：轻量切换 vs 高影响操作（Accept / Undo / Restore）
 */
fun HapticFeedback.performLightSelection() {
    performHapticFeedback(HapticFeedbackType.TextHandleMove)
}

fun HapticFeedback.performImpactConfirm() {
    performHapticFeedback(HapticFeedbackType.LongPress)
}
```

