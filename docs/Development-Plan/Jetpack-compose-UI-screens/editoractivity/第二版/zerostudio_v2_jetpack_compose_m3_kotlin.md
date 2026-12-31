# ZeroStudio V2 代码编辑器 — Jetpack Compose Material 3 完整源码 (Kotlin)

本文件提供 **ZeroStudio 代码编辑器 V2** 的完整 Jetpack Compose Material 3 实现，严格对应画布中的 V2 手机竖屏（Compact）与平板大屏（Expanded）交互设计：

- **双行顶部应用栏 (`IdeEditorV2TopBar.kt`)**：
  - **Row 1**：左侧抽屉入口、交互式 **项目切换器（Project Switcher）** 下拉菜单（`ZeroStudio` / `ComposeKit` / `GradleCore`）、构建/运行/调试/停止/Gradle 同步按钮、右侧抽屉入口，以及右上角 Material 3 级联溢出菜单（`more_vert`，支持 `文件 / 编辑 / 构建 / 运行 / Git 与云端 / 工具` 六大分类下钻）。
  - **Row 2**：快捷操作工具栏（`撤销 / 重做 / 保存 / 格式化 / 注释` + `全局搜索 / 终端 / Git 提交 / 云端 PR / AI 助手`），支持展开 `Search Everywhere` 搜索栏与 IDEA 下划线文件标签页。
- **M3 标准底部抽屉 (`IdeEditorV2BottomSheet.kt`)**：
  - 顶部 **紧凑型拖拽手柄栏**（压缩高度设计）：左侧显示光标位置（`11:24` 点击跳转）与编码切换（`UTF-8` / `UTF-16` / `GBK`），居中为细长 M3 拖拽手柄（支持点击展开/收起与上下滑动手势），右侧显示 Git 领先提交数（`↑3`）与诊断状态（`✓ 0`）。
  - 手柄下方紧贴 **2×10 快捷符号与光标导航网格**，底部可展开 `Terminal / Git / Build / Logcat / Problems` 工具面板。
- **全功能左右侧滑抽屉 (`IdeEditorV2Drawers.kt`)** 与 **自适应宿主 (`IdeEditorV2AdaptiveScreen.kt`)**。

---

## 1. 数据模型与 V2 编辑器状态 (`IdeEditorV2State.kt`)

```kotlin
package com.example.zerostudio.ui.editor.v2

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class GitGutterType { ADDED, MODIFIED }
enum class LeftDrawerMode { PROJECT, GIT_COMMIT, BRANCHES }
enum class RightDrawerTab { AI_ASSISTANT, CLOUD_PR, CICD }
enum class BottomSheetTab(val label: String) {
    TERMINAL("Terminal"),
    GIT("Git"),
    BUILD("Build"),
    LOGCAT("Logcat"),
    PROBLEMS("0")
}

enum class OverflowCategory(val label: String) {
    FILE("文件 (File)"),
    EDIT("编辑 (Edit)"),
    BUILD("构建 (Build)"),
    RUN("运行 (Run)"),
    GIT("Git 与云端"),
    TOOLS("工具 (Tools)")
}

@Immutable
data class EditSnapshot(
    val fileName: String,
    val lineIndex: Int,
    val previousText: String
)

@Immutable
data class IdeFileModel(
    val name: String,
    val badge: String,
    val gitStatus: String? = null,
    val lines: List<String>
)

@Immutable
data class GitStagedFile(
    val path: String,
    val diffBadge: String,
    val checked: Boolean = true
)

class IdeEditorV2State {
    // 项目切换状态
    val projects = listOf("ZeroStudio", "ComposeKit", "GradleCore")
    var activeProject by mutableStateOf("ZeroStudio")
    var projectMenuExpanded by mutableStateOf(false)

    // 文件与标签页
    val fileOrder = listOf("MainActivity.kt", "OnboardingScreen.kt", "build.gradle.kts", "AndroidManifest.xml")
    val files = mutableStateMapOf(
        "MainActivity.kt" to IdeFileModel(
            name = "MainActivity.kt",
            badge = "K",
            gitStatus = "M",
            lines = listOf(
                "package com.example.zerostudio",
                "",
                "import android.os.Bundle",
                "import androidx.activity.ComponentActivity",
                "import androidx.activity.compose.setContent",
                "import androidx.compose.material3.MaterialTheme",
                "import androidx.compose.material3.Surface",
                "",
                "class MainActivity : ComponentActivity() {",
                "    override fun onCreate(savedInstanceState: Bundle?) {",
                "        super.onCreate(savedInstanceState)",
                "        setContent {",
                "            ZeroStudioTheme {",
                "                Surface(color = MaterialTheme.colorScheme.background) {",
                "                    OnboardingScreen()",
                "                }",
                "            }",
                "        }",
                "    }",
                "}"
            )
        ),
        "OnboardingScreen.kt" to IdeFileModel(
            name = "OnboardingScreen.kt",
            badge = "K",
            gitStatus = "U",
            lines = listOf(
                "package com.example.zerostudio.ui",
                "",
                "import androidx.compose.foundation.layout.*",
                "import androidx.compose.material3.*",
                "import androidx.compose.runtime.Composable",
                "",
                "@Composable",
                "fun OnboardingScreen() {",
                "    Column(modifier = Modifier.fillMaxSize()) {",
                "        Text(\"ZeroStudio IDE\", style = MaterialTheme.typography.headlineMedium)",
                "    }",
                "}"
            )
        ),
        "build.gradle.kts" to IdeFileModel(
            name = "build.gradle.kts",
            badge = "G",
            gitStatus = "C",
            lines = listOf(
                "plugins {",
                "    id(\"com.android.application\")",
                "    id(\"org.jetbrains.kotlin.android\")",
                "}",
                "",
                "android {",
                "    namespace = \"com.example.zerostudio\"",
                "    compileSdk = 35",
                "}"
            )
        ),
        "AndroidManifest.xml" to IdeFileModel(
            name = "AndroidManifest.xml",
            badge = "X",
            gitStatus = null,
            lines = listOf(
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">",
                "    <application android:label=\"ZeroStudio\">",
                "        <activity android:name=\".MainActivity\" android:exported=\"true\" />",
                "    </application>",
                "</manifest>"
            )
        )
    )

    var currentFile by mutableStateOf("MainActivity.kt")
    val openTabs = mutableStateListOf("MainActivity.kt", "OnboardingScreen.kt", "build.gradle.kts")

    // Git Gutter 变更行标记 (0-based index)
    val gitGutterMap: Map<String, Map<Int, GitGutterType>> = mapOf(
        "MainActivity.kt" to mapOf(
            3 to GitGutterType.ADDED,
            4 to GitGutterType.ADDED,
            10 to GitGutterType.MODIFIED,
            11 to GitGutterType.MODIFIED,
            13 to GitGutterType.MODIFIED
        ),
        "OnboardingScreen.kt" to mapOf(
            6 to GitGutterType.ADDED,
            7 to GitGutterType.ADDED,
            9 to GitGutterType.MODIFIED
        ),
        "build.gradle.kts" to mapOf(
            6 to GitGutterType.MODIFIED,
            7 to GitGutterType.MODIFIED
        )
    )

    // 光标与编码
    var cursorLine by mutableIntStateOf(11)
    var cursorCol by mutableIntStateOf(24)
    val encodings = listOf("UTF-8", "UTF-16", "GBK")
    private var encodingIdx by mutableIntStateOf(0)
    val currentEncoding: String get() = encodings[encodingIdx]

    // Undo / Redo 栈
    private val undoStack = ArrayDeque<EditSnapshot>()
    private val redoStack = ArrayDeque<EditSnapshot>()

    // 搜索栏 & 底部抽屉 & 左右抽屉 & 溢出菜单
    var searchVisible by mutableStateOf(false)
    var searchQuery by mutableStateOf("")

    var bottomSheetExpanded by mutableStateOf(false)
    var activeBottomTab by mutableStateOf(BottomSheetTab.TERMINAL)
    var bottomConsoleLines by mutableStateOf(
        listOf(
            "~/ZeroStudioApp (feat/ci-pipeline) $ ./gradlew assembleDebug",
            "BUILD SUCCESSFUL in 2s · 18 actionable tasks"
        )
    )

    var leftDrawerOpen by mutableStateOf(false)
    var leftDrawerMode by mutableStateOf(LeftDrawerMode.PROJECT)
    var leftToastMessage by mutableStateOf<String?>(null)

    var rightDrawerOpen by mutableStateOf(false)
    var rightDrawerTab by mutableStateOf(RightDrawerTab.AI_ASSISTANT)

    var overflowMenuExpanded by mutableStateOf(false)
    var overflowSubCategory by mutableStateOf<OverflowCategory?>(null)

    val stagedFiles = mutableStateListOf(
        GitStagedFile("MainActivity.kt", "M +18 -4", checked = true),
        GitStagedFile(".github/workflows/ci.yml", "A +30", checked = true)
    )
    var commitMessage by mutableStateOf("")

    fun selectProject(name: String) {
        activeProject = name
        projectMenuExpanded = false
    }

    fun openFile(name: String) {
        if (!openTabs.contains(name)) openTabs.add(name)
        currentFile = name
        cursorLine = 1
        cursorCol = 1
    }

    fun closeTab(name: String) {
        if (openTabs.size <= 1) return
        val idx = openTabs.indexOf(name)
        openTabs.remove(name)
        if (currentFile == name) {
            currentFile = openTabs[maxOf(0, idx - 1)]
        }
    }

    fun moveCursor(dLine: Int, dCol: Int) {
        val lineCount = files[currentFile]?.lines?.size ?: 1
        cursorLine = (cursorLine + dLine).coerceIn(1, lineCount)
        cursorCol = (cursorCol + dCol).coerceAtLeast(1)
    }

    fun cycleCursorJump() {
        if (cursorLine == 11) {
            cursorLine = 1
            cursorCol = 1
        } else {
            cursorLine = 11
            cursorCol = 24
        }
    }

    fun cycleEncoding() {
        encodingIdx = (encodingIdx + 1) % encodings.size
    }

    fun insertSymbol(symbol: String) {
        val file = files[currentFile] ?: return
        val idx = (cursorLine - 1).coerceIn(0, file.lines.lastIndex)
        undoStack.addLast(EditSnapshot(currentFile, idx, file.lines[idx]))
        redoStack.clear()
        val updated = file.lines.toMutableList()
        updated[idx] = updated[idx] + symbol
        files[currentFile] = file.copy(lines = updated)
        cursorCol += symbol.length
    }

    fun undo() {
        val file = files[currentFile] ?: return
        val prev = undoStack.removeLastOrNull() ?: return
        if (prev.fileName == currentFile) {
            redoStack.addLast(EditSnapshot(currentFile, prev.lineIndex, file.lines[prev.lineIndex]))
            val updated = file.lines.toMutableList()
            updated[prev.lineIndex] = prev.previousText
            files[currentFile] = file.copy(lines = updated)
        }
    }

    fun redo() {
        val file = files[currentFile] ?: return
        val next = redoStack.removeLastOrNull() ?: return
        if (next.fileName == currentFile) {
            undoStack.addLast(EditSnapshot(currentFile, next.lineIndex, file.lines[next.lineIndex]))
            val updated = file.lines.toMutableList()
            updated[next.lineIndex] = next.previousText
            files[currentFile] = file.copy(lines = updated)
        }
    }

    fun toggleLineComment() {
        val file = files[currentFile] ?: return
        val idx = (cursorLine - 1).coerceIn(0, file.lines.lastIndex)
        undoStack.addLast(EditSnapshot(currentFile, idx, file.lines[idx]))
        val updated = file.lines.toMutableList()
        val line = updated[idx]
        updated[idx] = if (line.trimStart().startsWith("// ")) line.replaceFirst("// ", "") else "// $line"
        files[currentFile] = file.copy(lines = updated)
    }

    fun openBottomTab(tab: BottomSheetTab) {
        activeBottomTab = tab
        bottomSheetExpanded = true
        bottomConsoleLines = when (tab) {
            BottomSheetTab.TERMINAL -> listOf(
                "~/ZeroStudioApp (feat/ci-pipeline) $ ./gradlew assembleDebug",
                "BUILD SUCCESSFUL in 2s · 18 actionable tasks"
            )
            BottomSheetTab.GIT -> listOf(
                "* 7b2a9d1 (HEAD -> feat/ci-pipeline) feat: wire M3 bottom sheet",
                "* 9f3c21a (origin/main) chore: release v2.4.0"
            )
            BottomSheetTab.BUILD -> listOf(
                "> Task :app:assembleDebug",
                "BUILD SUCCESSFUL in 2s · 18 actionable tasks"
            )
            BottomSheetTab.LOGCAT -> listOf(
                "I/ZeroStudio: Compose M3 BottomSheet attached",
                "D/GitDaemon: 3 commits ahead of origin"
            )
            BottomSheetTab.PROBLEMS -> listOf(
                "No errors or warnings in $currentFile"
            )
        }
    }

    fun runBuildAction(action: String) {
        openBottomTab(BottomSheetTab.BUILD)
        bottomConsoleLines = when (action) {
            "run" -> listOf(
                "> Installing app-debug.apk on Pixel 8 API 35...",
                "Launched MainActivity in 840ms"
            )
            "debug" -> listOf("> Debugger attached on port 8700 (JDWP)")
            "stop" -> listOf("> Process com.example.zerostudio terminated")
            "sync" -> listOf("> Gradle sync finished in 1.4s")
            else -> listOf(
                "> Task :app:compileDebugKotlin UP-TO-DATE",
                "BUILD SUCCESSFUL"
            )
        }
    }

    fun saveCurrentFile() {
        openBottomTab(BottomSheetTab.BUILD)
        bottomConsoleLines = listOf(
            "> Saved $currentFile ($currentEncoding)",
            "All changes written to workspace"
        )
    }

    fun formatCurrentCode() {
        openBottomTab(BottomSheetTab.BUILD)
        bottomConsoleLines = listOf(
            "> ktlintFormat $currentFile",
            "Formatted 0 issues"
        )
    }
}
```

---

## 2. 双行顶部应用栏、项目切换器与 M3 级联菜单 (`IdeEditorV2TopBar.kt`)

```kotlin
package com.example.zerostudio.ui.editor.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun IdeEditorV2TopBar(
    state: IdeEditorV2State,
    showDrawerTriggers: Boolean = true
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: 左抽屉 + 项目切换器 + 构建/运行/调试/停止/同步 + 右抽屉 + M3 三点溢出菜单
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (showDrawerTriggers) {
                        CompactIconAction(
                            icon = Icons.Outlined.Menu,
                            contentDescription = "打开左侧抽屉",
                            onClick = {
                                state.leftDrawerMode = LeftDrawerMode.PROJECT
                                state.leftDrawerOpen = true
                            }
                        )
                    }

                    // 项目切换器 (Project Switcher)
                    Box {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.clickable { state.projectMenuExpanded = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = "切换项目",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = state.activeProject,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = state.projectMenuExpanded,
                            onDismissRequest = { state.projectMenuExpanded = false }
                        ) {
                            state.projects.forEach { project ->
                                val selected = project == state.activeProject
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = project,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    trailingIcon = {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    },
                                    onClick = { state.selectProject(project) }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                text = {
                                    Text(
                                        text = "管理项目工作区",
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    state.projectMenuExpanded = false
                                    state.leftDrawerMode = LeftDrawerMode.PROJECT
                                    state.leftDrawerOpen = true
                                }
                            )
                        }
                    }
                }

                // 右侧操作组
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    CompactIconAction(Icons.Outlined.Build, "构建项目") { state.runBuildAction("make") }
                    CompactIconAction(
                        icon = Icons.Filled.PlayArrow,
                        contentDescription = "运行",
                        tint = Color(0xFF2E7D32),
                        containerColor = Color(0xFF2E7D32).copy(alpha = 0.14f)
                    ) { state.runBuildAction("run") }
                    CompactIconAction(Icons.Outlined.BugReport, "调试") { state.runBuildAction("debug") }
                    CompactIconAction(
                        icon = Icons.Filled.Stop,
                        contentDescription = "停止运行",
                        tint = MaterialTheme.colorScheme.error
                    ) { state.runBuildAction("stop") }
                    CompactIconAction(Icons.Outlined.Sync, "Gradle 同步") { state.runBuildAction("sync") }

                    if (showDrawerTriggers) {
                        VerticalDivider(
                            modifier = Modifier
                                .height(16.dp)
                                .padding(horizontal = 2.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        CompactIconAction(Icons.Outlined.Menu, "打开右侧抽屉") {
                            state.rightDrawerOpen = true
                        }
                    }

                    // M3 级联溢出菜单 (more_vert)
                    Box {
                        CompactIconAction(Icons.Outlined.MoreVert, "主菜单") {
                            state.overflowSubCategory = null
                            state.overflowMenuExpanded = true
                        }
                        M3CascadingOverflowMenu(state = state)
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Row 2: 快捷操作工具栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    CompactIconAction(Icons.AutoMirrored.Outlined.Undo, "撤销") { state.undo() }
                    CompactIconAction(Icons.AutoMirrored.Outlined.Redo, "重做") { state.redo() }
                    CompactIconAction(Icons.Outlined.Save, "保存") { state.saveCurrentFile() }
                    CompactIconAction(Icons.AutoMirrored.Outlined.FormatAlignLeft, "格式化代码") { state.formatCurrentCode() }
                    CompactIconAction(Icons.Outlined.Code, "注释/取消注释") { state.toggleLineComment() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    CompactIconAction(Icons.Outlined.Search, "全局搜索") { state.searchVisible = !state.searchVisible }
                    CompactIconAction(Icons.Outlined.Terminal, "打开终端") { state.openBottomTab(BottomSheetTab.TERMINAL) }
                    CompactIconAction(Icons.Outlined.Commit, "Git 提交") {
                        state.leftDrawerMode = LeftDrawerMode.GIT_COMMIT
                        state.leftDrawerOpen = true
                    }
                    CompactIconAction(Icons.Outlined.Hub, "云端 PR") {
                        state.rightDrawerTab = RightDrawerTab.CLOUD_PR
                        state.rightDrawerOpen = true
                    }
                    CompactIconAction(
                        icon = Icons.Outlined.AutoAwesome,
                        contentDescription = "AI 助手",
                        tint = MaterialTheme.colorScheme.primary
                    ) {
                        state.rightDrawerTab = RightDrawerTab.AI_ASSISTANT
                        state.rightDrawerOpen = true
                    }
                }
            }

            // Search Everywhere 展开条
            AnimatedVisibility(visible = state.searchVisible) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = { state.searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (state.searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search Everywhere (文件、类、操作)...",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // IDEA 下划线文件标签栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.openTabs.forEach { tabName ->
                    val file = state.files[tabName]
                    val active = tabName == state.currentFile
                    Column(
                        modifier = Modifier
                            .background(
                                if (active) MaterialTheme.colorScheme.surfaceContainerLowest
                                else Color.Transparent
                            )
                            .clickable { state.openFile(tabName) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = file?.badge ?: "F",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (file?.badge == "G") Color(0xFF00796B) else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = tabName,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (active && state.openTabs.size > 1) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "关闭标签",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { state.closeTab(tabName) }
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .height(2.dp)
                                .fillMaxWidth()
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactIconAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = Color.Transparent,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun M3CascadingOverflowMenu(state: IdeEditorV2State) {
    DropdownMenu(
        expanded = state.overflowMenuExpanded,
        onDismissRequest = {
            state.overflowMenuExpanded = false
            state.overflowSubCategory = null
        },
        modifier = Modifier.widthIn(min = 232.dp, max = 268.dp)
    ) {
        val sub = state.overflowSubCategory
        if (sub == null) {
            OverflowCategory.entries.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.label) },
                    trailingIcon = {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null)
                    },
                    onClick = { state.overflowSubCategory = category }
                )
            }
        } else {
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                text = {
                    Text(
                        text = "返回菜单",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                onClick = { state.overflowSubCategory = null }
            )
            HorizontalDivider()
            when (sub) {
                OverflowCategory.FILE -> {
                    MenuActionItem("新建文件 / 类", "Ctrl+N") {
                        state.overflowMenuExpanded = false
                        state.leftDrawerMode = LeftDrawerMode.PROJECT
                        state.leftDrawerOpen = true
                    }
                    MenuActionItem("保存全部", "Ctrl+S") {
                        state.overflowMenuExpanded = false
                        state.saveCurrentFile()
                    }
                    HorizontalDivider()
                    MenuActionItem("Sync Gradle", "") {
                        state.overflowMenuExpanded = false
                        state.runBuildAction("sync")
                    }
                }
                OverflowCategory.EDIT -> {
                    MenuActionItem("撤销", "Ctrl+Z") { state.overflowMenuExpanded = false; state.undo() }
                    MenuActionItem("重做", "Ctrl+Shift+Z") { state.overflowMenuExpanded = false; state.redo() }
                    HorizontalDivider()
                    MenuActionItem("全局搜索", "Shift+Shift") {
                        state.overflowMenuExpanded = false
                        state.searchVisible = !state.searchVisible
                    }
                    MenuActionItem("格式化代码", "Ctrl+Alt+L") {
                        state.overflowMenuExpanded = false
                        state.formatCurrentCode()
                    }
                }
                OverflowCategory.BUILD -> {
                    MenuActionItem("Make Project", "Ctrl+F9") { state.overflowMenuExpanded = false; state.runBuildAction("make") }
                    MenuActionItem("Rebuild Project", "") { state.overflowMenuExpanded = false; state.runBuildAction("make") }
                    MenuActionItem("Clean Project", "") { state.overflowMenuExpanded = false; state.runBuildAction("sync") }
                }
                OverflowCategory.RUN -> {
                    MenuActionItem("Run 'app'", "Shift+F10") { state.overflowMenuExpanded = false; state.runBuildAction("run") }
                    MenuActionItem("Debug 'app'", "Shift+F9") { state.overflowMenuExpanded = false; state.runBuildAction("debug") }
                    HorizontalDivider()
                    MenuActionItem("Stop 'app'", "Ctrl+F2") { state.overflowMenuExpanded = false; state.runBuildAction("stop") }
                }
                OverflowCategory.GIT -> {
                    MenuActionItem("提交变更...", "Ctrl+K") {
                        state.overflowMenuExpanded = false
                        state.leftDrawerMode = LeftDrawerMode.GIT_COMMIT
                        state.leftDrawerOpen = true
                    }
                    MenuActionItem("Git 日志与分支", "") {
                        state.overflowMenuExpanded = false
                        state.openBottomTab(BottomSheetTab.GIT)
                    }
                    HorizontalDivider()
                    MenuActionItem("云端 PR / 代码审查", "") {
                        state.overflowMenuExpanded = false
                        state.rightDrawerTab = RightDrawerTab.CLOUD_PR
                        state.rightDrawerOpen = true
                    }
                    MenuActionItem("CI/CD 流水线", "") {
                        state.overflowMenuExpanded = false
                        state.rightDrawerTab = RightDrawerTab.CICD
                        state.rightDrawerOpen = true
                    }
                }
                OverflowCategory.TOOLS -> {
                    MenuActionItem("AI 编程助手", "") {
                        state.overflowMenuExpanded = false
                        state.rightDrawerTab = RightDrawerTab.AI_ASSISTANT
                        state.rightDrawerOpen = true
                    }
                    MenuActionItem("打开终端", "Alt+F12") {
                        state.overflowMenuExpanded = false
                        state.openBottomTab(BottomSheetTab.TERMINAL)
                    }
                    HorizontalDivider()
                    MenuActionItem("Logcat 日志", "") {
                        state.overflowMenuExpanded = false
                        state.openBottomTab(BottomSheetTab.LOGCAT)
                    }
                    MenuActionItem("问题面板", "") {
                        state.overflowMenuExpanded = false
                        state.openBottomTab(BottomSheetTab.PROBLEMS)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuActionItem(
    label: String,
    shortcut: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = if (shortcut.isNotEmpty()) {
            {
                Text(
                    text = shortcut,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else null,
        onClick = onClick
    )
}
```

---

## 3. 代码编辑器画布 (`IdeEditorV2CodeCanvas.kt`)

```kotlin
package com.example.zerostudio.ui.editor.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun IdeEditorV2CodeCanvas(
    state: IdeEditorV2State,
    modifier: Modifier = Modifier
) {
    val file = state.files[state.currentFile]
    val gutter = state.gitGutterMap[state.currentFile].orEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            file?.lines?.forEachIndexed { index, rawLine ->
                val lineNumber = index + 1
                val isActive = lineNumber == state.cursorLine
                val gutterType = gutter[index]

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (isActive) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                            else Color.Transparent
                        )
                        .clickable { state.cursorLine = lineNumber }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lineNumber.toString(),
                        modifier = Modifier.width(22.dp),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(14.dp)
                            .clip(CircleShape)
                            .background(
                                when (gutterType) {
                                    GitGutterType.ADDED -> Color(0xFF2E7D32)
                                    GitGutterType.MODIFIED -> MaterialTheme.colorScheme.primary
                                    null -> Color.Transparent
                                }
                            )
                    )

                    Text(
                        text = highlightKotlinLine(
                            rawLine,
                            keywordColor = Color(0xFF5C6BC0),
                            stringColor = Color(0xFF2E7D32),
                            typeColor = MaterialTheme.colorScheme.primary,
                            defaultColor = MaterialTheme.colorScheme.onSurface
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    )
                }
            }
        }
    }
}

private fun highlightKotlinLine(
    line: String,
    keywordColor: Color,
    stringColor: Color,
    typeColor: Color,
    defaultColor: Color
): AnnotatedString = buildAnnotatedString {
    append(line)
    addStyle(SpanStyle(color = defaultColor), 0, line.length)

    val keywords = Regex("\\b(package|import|class|fun|override|val|var|super)\\b")
    keywords.findAll(line).forEach {
        addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
    }

    val types = Regex("(@Composable|ComponentActivity|Bundle|Surface|ZeroStudioTheme|MaterialTheme)\\b")
    types.findAll(line).forEach {
        addStyle(SpanStyle(color = typeColor), it.range.first, it.range.last + 1)
    }

    val strings = Regex("\".*?\"")
    strings.findAll(line).forEach {
        addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
    }
}
```

---

## 4. M3 紧凑手柄底部抽屉与 2×10 符号栏 (`IdeEditorV2BottomSheet.kt`)

```kotlin
package com.example.zerostudio.ui.editor.v2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun IdeEditorV2BottomSheet(
    state: IdeEditorV2State,
    modifier: Modifier = Modifier
) {
    val row1Keys = listOf("←", "↑", "→", "\"", "'", ".", ",", "/", "//", ":")
    val row2Keys = listOf(";", "↓", "#", "+", "-", "*", "=", "|", "~", "(")

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 紧凑型底部抽屉手柄栏（高度压缩约 35-40%）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (dragAmount < -12f) state.bottomSheetExpanded = true
                            else if (dragAmount > 12f) state.bottomSheetExpanded = false
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // 左侧状态：光标行列 + 编码切换
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clickable { state.cycleCursorJump() }
                    ) {
                        Text(
                            text = "${state.cursorLine}:${state.cursorCol}",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                    Text(
                        text = state.currentEncoding,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { state.cycleEncoding() }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 居中细长 M3 拖拽手柄
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { state.bottomSheetExpanded = !state.bottomSheetExpanded }
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(32.dp)
                            .height(2.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                    )
                }

                // 右侧状态：Git 领先提交数 + 诊断状态
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { state.openBottomTab(BottomSheetTab.GIT) }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Commit,
                            contentDescription = "Git 分支状态",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "↑3",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { state.openBottomTab(BottomSheetTab.PROBLEMS) }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = "问题与服务状态",
                            tint = Color(0xFF2E7D32),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "0",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 2x10 快捷符号与光标导航栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                SymbolKeyRow(keys = row1Keys, state = state)
                SymbolKeyRow(keys = row2Keys, state = state)
            }

            // 可展开底部工具面板 (Terminal / Git / Build / Logcat / Problems)
            AnimatedVisibility(visible = state.bottomSheetExpanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BottomSheetTab.entries.forEach { tab ->
                                val selected = tab == state.activeBottomTab
                                val icon = when (tab) {
                                    BottomSheetTab.TERMINAL -> Icons.Outlined.Terminal
                                    BottomSheetTab.GIT -> Icons.Outlined.Commit
                                    BottomSheetTab.BUILD -> Icons.Outlined.Build
                                    BottomSheetTab.LOGCAT -> Icons.Outlined.BugReport
                                    BottomSheetTab.PROBLEMS -> Icons.Outlined.ErrorOutline
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                    modifier = Modifier.clickable { state.openBottomTab(tab) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "收起底部面板",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { state.bottomSheetExpanded = false }
                                .padding(4.dp)
                                .size(18.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 176.dp)
                            .background(Color(0xFF111318))
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.bottomConsoleLines.forEachIndexed { idx, line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                ),
                                color = if (idx == 0) Color(0xFF8CD3FF) else Color(0xFFC4C7C5)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SymbolKeyRow(
    keys: List<String>,
    state: IdeEditorV2State
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        keys.forEach { key ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable {
                        when (key) {
                            "←" -> state.moveCursor(0, -1)
                            "↑" -> state.moveCursor(-1, 0)
                            "→" -> state.moveCursor(0, 1)
                            "↓" -> state.moveCursor(1, 0)
                            else -> state.insertSymbol(key)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = key,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                )
            }
        }
    }
}
```

---

## 5. 左右全屏抽屉与自适应主入口 (`IdeEditorV2AdaptiveScreen.kt`)

```kotlin
package com.example.zerostudio.ui.editor.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun IdeEditorV2AdaptiveScreen(
    widthSizeClass: WindowWidthSizeClass,
    state: IdeEditorV2State = remember { IdeEditorV2State() }
) {
    val isExpanded = widthSizeClass == WindowWidthSizeClass.Expanded

    Box(modifier = Modifier.fillMaxSize()) {
        if (isExpanded) {
            // 平板/桌面大屏：左文件/Git 面板 + 中央编辑器 + 右侧 AI/PR/CI 面板
            Column(modifier = Modifier.fillMaxSize()) {
                IdeEditorV2TopBar(state = state, showDrawerTriggers = false)
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LeftSidebarContent(
                        state = state,
                        isFullScreenModal = false,
                        modifier = Modifier.width(260.dp).fillMaxHeight()
                    )
                    VerticalDivider()
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        IdeEditorV2CodeCanvas(state = state, modifier = Modifier.weight(1f))
                        IdeEditorV2BottomSheet(state = state)
                    }
                    VerticalDivider()
                    RightSidebarContent(
                        state = state,
                        isFullScreenModal = false,
                        modifier = Modifier.width(290.dp).fillMaxHeight()
                    )
                }
            }
        } else {
            // 竖屏手机 (Compact)
            Scaffold(
                topBar = { IdeEditorV2TopBar(state = state, showDrawerTriggers = true) },
                bottomBar = { IdeEditorV2BottomSheet(state = state) }
            ) { innerPadding ->
                IdeEditorV2CodeCanvas(
                    state = state,
                    modifier = Modifier.padding(innerPadding)
                )
            }

            if (state.leftDrawerOpen) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    LeftSidebarContent(state = state, isFullScreenModal = true)
                }
            }

            if (state.rightDrawerOpen) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    RightSidebarContent(state = state, isFullScreenModal = true)
                }
            }
        }
    }
}

@Composable
private fun LeftSidebarContent(
    state: IdeEditorV2State,
    isFullScreenModal: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isFullScreenModal) {
                    IconButton(onClick = { state.leftDrawerOpen = false }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回编辑器")
                    }
                }
                Column {
                    Text(state.activeProject, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "feat/ci-pipeline · ↑3 ↓1",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { state.leftToastMessage = "git pull --rebase 完成" }) {
                    Icon(Icons.Outlined.ArrowDownward, contentDescription = "Pull")
                }
                IconButton(onClick = { state.leftToastMessage = "git push origin feat/ci-pipeline 成功" }) {
                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "Push", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = state.leftDrawerMode == LeftDrawerMode.PROJECT,
                onClick = { state.leftDrawerMode = LeftDrawerMode.PROJECT },
                label = { Text("文件树") }
            )
            FilterChip(
                selected = state.leftDrawerMode == LeftDrawerMode.GIT_COMMIT,
                onClick = { state.leftDrawerMode = LeftDrawerMode.GIT_COMMIT },
                label = { Text("Git 提交") }
            )
            FilterChip(
                selected = state.leftDrawerMode == LeftDrawerMode.BRANCHES,
                onClick = { state.leftDrawerMode = LeftDrawerMode.BRANCHES },
                label = { Text("分支") }
            )
        }

        state.leftToastMessage?.let { msg ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.inverseSurface
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.inverseOnSurface
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (state.leftDrawerMode) {
                LeftDrawerMode.PROJECT -> {
                    state.fileOrder.forEach { fileName ->
                        val item = state.files[fileName]
                        val selected = fileName == state.currentFile
                        Surface(
                            shape = CircleShape,
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    state.openFile(fileName)
                                    if (isFullScreenModal) state.leftDrawerOpen = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(fileName, style = MaterialTheme.typography.bodyMedium)
                                item?.gitStatus?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
                LeftDrawerMode.GIT_COMMIT -> {
                    state.stagedFiles.forEachIndexed { idx, file ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = file.checked,
                                    onCheckedChange = { state.stagedFiles[idx] = file.copy(checked = it) }
                                )
                                Text(file.path, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            }
                            Text(file.diffBadge, style = MaterialTheme.typography.labelSmall, color = Color(0xFF2E7D32))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedTextField(
                        value = state.commitMessage,
                        onValueChange = { state.commitMessage = it },
                        placeholder = { Text("Commit message...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { state.leftToastMessage = "已创建本地 Commit 7b2a9d1" },
                            modifier = Modifier.weight(1f)
                        ) { Text("Commit") }
                        Button(
                            onClick = { state.leftToastMessage = "已 Commit 并 Push 到 origin/feat/ci-pipeline" },
                            modifier = Modifier.weight(1f)
                        ) { Text("Commit & Push") }
                    }
                }
                LeftDrawerMode.BRANCHES -> {
                    listOf("feat/ci-pipeline" to "HEAD · ↑3", "main" to "9f3c21a").forEach { (branch, tag) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { state.leftToastMessage = "已切换到 $branch" }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(branch, fontFamily = FontFamily.Monospace)
                                Text(tag, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RightSidebarContent(
    state: IdeEditorV2State,
    isFullScreenModal: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Hub, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("工作台扩展面板", style = MaterialTheme.typography.titleMedium)
            }
            if (isFullScreenModal) {
                IconButton(onClick = { state.rightDrawerOpen = false }) {
                    Icon(Icons.Outlined.Close, contentDescription = "返回编辑器")
                }
            }
        }

        PrimaryTabRow(selectedTabIndex = state.rightDrawerTab.ordinal) {
            RightDrawerTab.entries.forEach { tab ->
                val title = when (tab) {
                    RightDrawerTab.AI_ASSISTANT -> "AI 助手"
                    RightDrawerTab.CLOUD_PR -> "云端 PR"
                    RightDrawerTab.CICD -> "CI/CD"
                }
                Tab(
                    selected = state.rightDrawerTab == tab,
                    onClick = { state.rightDrawerTab = tab },
                    text = { Text(title) }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state.rightDrawerTab) {
                RightDrawerTab.AI_ASSISTANT -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("ZeroStudio AI · 代码诊断", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            Text("当前 ${state.currentFile} 第 ${state.cursorLine} 行无编译警告，建议将 BottomSheet 状态抽离至 IdeEditorV2State。")
                        }
                    }
                }
                RightDrawerTab.CLOUD_PR -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("GitHub · PR #128 · Checks Passed", color = Color(0xFF2E7D32), style = MaterialTheme.typography.labelLarge)
                            Text("feat: M3 BottomSheet & Overflow Menu", style = MaterialTheme.typography.titleMedium)
                            Text("feat/ci-pipeline → main · 2/2 Reviewers Approved", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                RightDrawerTab.CICD -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Android CI #412 · Success (2m 14s)", color = Color(0xFF2E7D32), style = MaterialTheme.typography.titleSmall)
                            Text("assembleDebug ✓ · ktlintCheck ✓ · testDebug ✓", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
```
