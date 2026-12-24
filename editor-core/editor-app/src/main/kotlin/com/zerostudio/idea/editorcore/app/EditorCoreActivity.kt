package com.zerostudio.idea.editorcore.app

import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.editor.api.widget.EditorWidgetConfiguration
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editorcore.compose.SoraCodeEditor
import com.zerostudio.idea.editorcore.compose.rememberSoraCodeEditorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.measureTimeMillis

private data class IdeFile(val name: String, val path: String, val badge: String, val text: String)
private enum class LeftTool { PROJECT, COMMIT, BRANCHES }
private enum class RightTool { AI, PULL_REQUESTS, PIPELINES }
private enum class BottomTool { BUILD, GIT, LOGCAT, TERMINAL, PROBLEMS, ENGINE }

private class IdeState {
  val files = listOf(
    IdeFile("EditorCoreActivity.kt", "editor-core/editor-app/src/main/kotlin/com/zerostudio/idea/editorcore/app/EditorCoreActivity.kt", "K", EDITOR_SAMPLE),
    IdeFile("build.gradle.kts", "editor-core/editor-app/build.gradle.kts", "G", GRADLE_SAMPLE),
    IdeFile("AndroidManifest.xml", "editor-core/editor-app/src/main/AndroidManifest.xml", "X", MANIFEST_SAMPLE),
    IdeFile("README.md", "editor-core/editor-app/README.md", "T", README_SAMPLE),
  )
  var selected by mutableStateOf(files.first().name)
  var leftTool by mutableStateOf(LeftTool.PROJECT)
  var rightTool by mutableStateOf(RightTool.AI)
  var bottomTool by mutableStateOf(BottomTool.BUILD)
  var leftOpen by mutableStateOf(false)
  var rightOpen by mutableStateOf(false)
  var leftExpanded by mutableStateOf(true)
  var rightExpanded by mutableStateOf(false)
  var bottomExpanded by mutableStateOf(false)
  var searchVisible by mutableStateOf(false)
  var search by mutableStateOf("")
  var commitMessage by mutableStateOf("")
  var aiPrompt by mutableStateOf("")
  var menu by mutableStateOf<String?>(null)
  var engineRunning by mutableStateOf(false)
  var engineReport by mutableStateOf("尚未执行大文本测试。")
  val staged = mutableStateMapOf("EditorCoreActivity.kt" to false, "build.gradle.kts" to false)
  val current: IdeFile get() = files.firstOrNull { it.name == selected } ?: files.first()
}

class EditorCoreActivity : androidx.activity.ComponentActivity() {
  override fun onCreate(savedInstanceState: android.os.Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    setContent {
      MaterialTheme {
        Surface(
          Modifier.fillMaxSize().statusBarsPadding(),
          color = MaterialTheme.colorScheme.surface,
        ) {
          IdeEditorAdaptiveScreen()
        }
      }
    }
  }
}

@Composable
private fun IdeEditorAdaptiveScreen() {
  val state = remember { IdeState() }
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val expanded = maxWidth >= 840.dp
    Scaffold(
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      topBar = { TopChrome(state, expanded) },
      bottomBar = { BottomTools(state) },
    ) { padding ->
      Row(Modifier.fillMaxSize().padding(padding)) {
        if (expanded && state.leftExpanded) {
          LeftDrawer(state, false, { state.leftExpanded = false }, Modifier.width(276.dp).fillMaxHeight())
          Rule()
        } else if (expanded) LeftStripe(state)
        EditorCanvas(state, expanded, Modifier.weight(1f).fillMaxHeight())
        if (expanded && state.rightExpanded) {
          Rule()
          RightDrawer(state, false, { state.rightExpanded = false }, Modifier.width(312.dp).fillMaxHeight())
        } else if (expanded) RightStripe(state)
      }
    }
    AnimatedVisibility(!expanded && state.leftOpen, Modifier.fillMaxSize(), enter = slideInHorizontally { -it } + fadeIn(), exit = slideOutHorizontally { -it } + fadeOut()) {
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        LeftDrawer(state, true, { state.leftOpen = false }, Modifier.fillMaxSize())
      }
    }
    AnimatedVisibility(!expanded && state.rightOpen, Modifier.fillMaxSize(), enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        RightDrawer(state, true, { state.rightOpen = false }, Modifier.fillMaxSize())
      }
    }
  }
}

@Composable
private fun TopChrome(state: IdeState, expanded: Boolean) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
    Column {
      Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolButton("☰", "左侧工具窗") { if (expanded) state.leftExpanded = !state.leftExpanded else state.leftOpen = true }
        val menus = if (expanded) listOf("File", "Edit", "View", "Navigate", "Code", "Build", "Run", "Git", "Tools") else listOf("文件", "编辑", "构建", "运行", "Git", "工具")
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
          menus.forEach { label ->
            Box {
              TextButton(onClick = { state.menu = if (state.menu == label) null else label }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (label == "Git") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
              }
              DropdownMenu(state.menu == label, { state.menu = null }) {
                val actions = when (label) {
                  "文件", "File" -> listOf("打开项目", "保存", "搜索文件")
                  "编辑", "Edit", "Navigate", "Code" -> listOf("撤销", "重做", "全局搜索")
                  "构建", "Build" -> listOf("Make Project", "Clean & Sync")
                  "运行", "Run" -> listOf("Run", "Debug", "Stop")
                  "Git" -> listOf("提交变更", "分支与历史", "云端 PR / CI")
                  else -> listOf("AI 助手", "打开终端", "大文本引擎测试")
                }
                actions.forEach { action ->
                  DropdownMenuItem(text = { Text(action) }, onClick = {
                    state.menu = null
                    when (action) {
                      "提交变更" -> { state.leftTool = LeftTool.COMMIT; if (expanded) state.leftExpanded = true else state.leftOpen = true }
                      "分支与历史" -> { state.leftTool = LeftTool.BRANCHES; if (expanded) state.leftExpanded = true else state.leftOpen = true }
                      "云端 PR / CI" -> { state.rightTool = RightTool.PULL_REQUESTS; if (expanded) state.rightExpanded = true else state.rightOpen = true }
                      "AI 助手" -> { state.rightTool = RightTool.AI; if (expanded) state.rightExpanded = true else state.rightOpen = true }
                      "打开终端" -> { state.bottomTool = BottomTool.TERMINAL; state.bottomExpanded = true }
                      "大文本引擎测试" -> { state.bottomTool = BottomTool.ENGINE; state.bottomExpanded = true }
                      "全局搜索", "搜索文件" -> state.searchVisible = true
                      else -> { state.bottomTool = BottomTool.BUILD; state.bottomExpanded = true }
                    }
                  })
                }
              }
            }
          }
        }
        ToolButton("☰", "右侧工具窗") { if (expanded) state.rightExpanded = !state.rightExpanded else state.rightOpen = true }
      }
      HorizontalDivider()
      Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          ToolButton("↶", "撤销") {}
          ToolButton("↷", "重做") {}
          ToolButton("▣", "保存") {}
          ToolButton("≡", "格式化") {}
          ToolButton(">_", "终端") { state.bottomTool = BottomTool.TERMINAL; state.bottomExpanded = true }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          ToolButton("⚒", "构建") { state.bottomTool = BottomTool.BUILD; state.bottomExpanded = true }
          Surface(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).clickable { state.bottomTool = BottomTool.BUILD; state.bottomExpanded = true }, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(contentAlignment = Alignment.Center) { Text("▶", color = MaterialTheme.colorScheme.onPrimaryContainer) }
          }
          ToolButton("🐞", "调试") { state.bottomTool = BottomTool.BUILD; state.bottomExpanded = true }
          if (expanded) ToolButton("■", "停止") {}
          ToolButton("⟳", "同步") {}
          ToolButton("⌕", "全局搜索") { state.searchVisible = !state.searchVisible }
        }
      }
      AnimatedVisibility(state.searchVisible) {
        Row(Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Text("⌕", Modifier.padding(end = 8.dp))
          BasicTextField(value = state.search, onValueChange = { state.search = it }, modifier = Modifier.weight(1f), singleLine = true, textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface))
          ToolButton("×", "关闭搜索") { state.searchVisible = false }
        }
      }
      Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState())) {
        state.files.forEach { file ->
          val selected = file.name == state.selected
          Column(Modifier.widthIn(min = 112.dp).background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer).clickable { state.selected = file.name }) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(file.badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
              Text(file.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
              if (selected) Text("×", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer))
          }
        }
      }
    }
  }
}

@Composable
private fun EditorCanvas(state: IdeState, expanded: Boolean, modifier: Modifier = Modifier) {
  val config = remember { EditorWidgetConfiguration(editable = true, wordWrap = false, lineNumbers = true, pinLineNumbers = true, highlightCurrentLine = true, highlightBracketPair = true, tabWidth = 4, textSizeSp = 14f) }
  Column(modifier.background(MaterialTheme.colorScheme.surface)) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(state.current.path, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text("main · Git 未连接", Modifier.padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
      }
    }
    val editorState = key(state.selected) { rememberSoraCodeEditorState() }
    SoraCodeEditor(
      modifier = Modifier.weight(1f).fillMaxWidth(),
      state = editorState,
      configuration = config,
      initialText = state.current.text,
    )
    if (!expanded) {
      Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
        val symbols = listOf("←", "↑", "→", "\"", "'", ".", ",", "/", "//", ":", ";", "↓", "#", "+", "-", "*", "=", "|", "~", "(")
        Column(Modifier.fillMaxWidth().padding(4.dp)) {
          symbols.chunked(10).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
              row.forEach { symbol ->
                Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { editorState.insertText(symbol) }, contentAlignment = Alignment.Center) {
                  Text(symbol, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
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
private fun LeftStripe(state: IdeState) {
  Column(Modifier.width(44.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    ToolButton("▤", "项目") { state.leftTool = LeftTool.PROJECT; state.leftExpanded = true }
    ToolButton("✓", "提交") { state.leftTool = LeftTool.COMMIT; state.leftExpanded = true }
    ToolButton("⑂", "分支") { state.leftTool = LeftTool.BRANCHES; state.leftExpanded = true }
  }
}

@Composable
private fun RightStripe(state: IdeState) {
  Column(Modifier.width(44.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    ToolButton("✦", "AI 助手") { state.rightTool = RightTool.AI; state.rightExpanded = true }
    ToolButton("⑂", "云端 PR") { state.rightTool = RightTool.PULL_REQUESTS; state.rightExpanded = true }
    ToolButton("◷", "CI/CD") { state.rightTool = RightTool.PIPELINES; state.rightExpanded = true }
  }
}

@Composable
private fun LeftDrawer(state: IdeState, fullscreen: Boolean, close: () -> Unit, modifier: Modifier = Modifier) {
  Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
      if (fullscreen) ToolButton("‹", "返回编辑器", close)
      Column(Modifier.weight(1f)) {
        Text("ZeroStudio Editor Core", style = MaterialTheme.typography.titleSmall)
        Text("本地演示工作区 · Git 未连接", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      ToolButton("↓", "Pull（未连接）") {}
      ToolButton("↑", "Push（未连接）") {}
      if (!fullscreen) ToolButton("−", "收起", close)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
      LeftTool.entries.forEach { tool -> FilterChip(state.leftTool == tool, { state.leftTool = tool }, label = { Text(when (tool) { LeftTool.PROJECT -> "文件树"; LeftTool.COMMIT -> "Git 提交"; LeftTool.BRANCHES -> "分支/历史" }) }) }
    }
    HorizontalDivider()
    when (state.leftTool) {
      LeftTool.PROJECT -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(10.dp)) {
        Text("项目", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        state.files.forEach { file ->
          Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (file.name == state.selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow).clickable { state.selected = file.name; if (fullscreen) close() }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(file.badge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(file.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
          }
        }
      }
      LeftTool.COMMIT -> Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("工作区变更", style = MaterialTheme.typography.titleSmall)
        Text("Git 后端尚未连接。以下为演示文件选择，不代表真实 Git 状态。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.files.take(2).forEach { file ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(state.staged[file.name] == true, { state.staged[file.name] = it })
            Text(file.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text("未检测", style = MaterialTheme.typography.labelSmall)
          }
        }
        OutlinedTextField(state.commitMessage, { state.commitMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("提交说明") }, minLines = 2)
        Button({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Commit & Push（未连接 Git）") }
      }
      LeftTool.BRANCHES -> Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("分支与历史", style = MaterialTheme.typography.titleSmall)
        Text("Git 仓库未连接，无法读取分支、提交历史或 ahead/behind 状态。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Pull") }
        OutlinedButton({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Push") }
      }
    }
  }
}

@Composable
private fun RightDrawer(state: IdeState, fullscreen: Boolean, close: () -> Unit, modifier: Modifier = Modifier) {
  Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("云端协同与 AI", style = MaterialTheme.typography.titleSmall)
        Text("服务连接状态", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      ToolButton(if (fullscreen) "‹" else "−", "关闭工具窗", close)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
      RightTool.entries.forEach { tool -> FilterChip(state.rightTool == tool, { state.rightTool = tool }, label = { Text(when (tool) { RightTool.AI -> "AI 助手"; RightTool.PULL_REQUESTS -> "云端 PR"; RightTool.PIPELINES -> "CI/CD" }) }) }
    }
    HorizontalDivider()
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      when (state.rightTool) {
        RightTool.AI -> Card {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI 编程助手", style = MaterialTheme.typography.titleMedium)
            Text("AI 服务未连接。接入模型服务后可展示对话、思考状态、代码审查和补丁预览。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("当前文件：" + state.current.name, style = MaterialTheme.typography.labelMedium)
          }
        }
        RightTool.PULL_REQUESTS -> Card {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("云端 Pull Requests", style = MaterialTheme.typography.titleMedium)
            Text("GitHub / Gitee / GitLab 账号尚未连接。", style = MaterialTheme.typography.bodyMedium)
            Text("连接后显示真实 PR、审查状态、Checks 和合并操作。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Squash & Merge") }
          }
        }
        RightTool.PIPELINES -> Card {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CI / CD 流水线", style = MaterialTheme.typography.titleMedium)
            Text("尚未连接代码托管平台。", style = MaterialTheme.typography.bodyMedium)
            Text("连接后读取真实 workflow、运行编号、阶段日志和构建产物。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("触发流水线") }
          }
        }
      }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
      Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(state.aiPrompt, { state.aiPrompt = it }, modifier = Modifier.weight(1f), placeholder = { Text("输入 AI / Git / PR 指令") }, singleLine = true)
        ToolButton("➤", "发送（AI 未连接）") {}
      }
    }
  }
}

@Composable
private fun BottomTools(state: IdeState) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp) {
    Column {
      AnimatedVisibility(state.bottomExpanded) {
        Column {
          Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.bottomTool.name + " · ZeroStudio Editor Core", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            ToolButton("−", "收起") { state.bottomExpanded = false }
          }
          when (state.bottomTool) {
            BottomTool.BUILD -> Console(listOf("Build 工具窗已就绪。", "Gradle 构建操作需要连接项目构建执行器。"))
            BottomTool.GIT -> Console(listOf("Git 后端未连接。", "连接仓库后显示 status、diff、log 和分支信息。"))
            BottomTool.LOGCAT -> Console(listOf("Logcat 数据源未连接。", "连接 Android 设备后显示实时日志。"))
            BottomTool.TERMINAL -> Console(listOf("Terminal 后端未连接。", "连接本地 proot / chroot 终端后可执行命令。"))
            BottomTool.PROBLEMS -> Console(listOf("问题检查器尚未接入诊断数据源。"))
            BottomTool.ENGINE -> EnginePanel(state)
          }
        }
      }
      Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          BottomTool.entries.forEach { tool ->
            FilterChip(state.bottomTool == tool && state.bottomExpanded, { state.bottomTool = tool; state.bottomExpanded = true }, label = { Text(when (tool) { BottomTool.BUILD -> "Build"; BottomTool.GIT -> "Git"; BottomTool.LOGCAT -> "Logcat"; BottomTool.TERMINAL -> "Terminal"; BottomTool.PROBLEMS -> "Problems"; BottomTool.ENGINE -> "Engine" }, style = MaterialTheme.typography.labelSmall) })
          }
        }
        ToolButton(if (state.bottomExpanded) "⌄" else "⌃", "展开或收起") { state.bottomExpanded = !state.bottomExpanded }
      }
    }
  }
}

@Composable
private fun Console(lines: List<String>) {
  Column(Modifier.fillMaxWidth().heightIn(min = 76.dp, max = 132.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    lines.forEach { Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant) }
  }
}

@Composable
private fun EnginePanel(state: IdeState) {
  val scope = rememberCoroutineScope()
  Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
    Text("Piece Tree 大文本验证", style = MaterialTheme.typography.titleSmall)
    Text("保留原 Activity 的分块构建和有界窗口读取测试。", style = MaterialTheme.typography.bodySmall)
    Button(enabled = !state.engineRunning, onClick = {
      scope.launch {
        state.engineRunning = true
        state.engineReport = "正在执行…"
        try {
          state.engineReport = withContext(Dispatchers.Default) {
            var report = ""
            val elapsed = measureTimeMillis {
              val builder = PieceTreeDocumentBuffer.Companion.Builder()
              val chunk = "0123456789abcdef\n".repeat(3_855)
              repeat(256) { builder.appendChunk(chunk) }
              val document = builder.build()
              try {
                val stats = document.statistics()
                val window = document.readWindow(document.lengthUtf16 / 2L, 4 * 1024)
                report = "逻辑 UTF-16：" + stats.logicalUtf16Units + "\n保留 UTF-16：" + stats.retainedUtf16Units + "\n行数：" + stats.lineCount + "\nPiece：" + stats.pieceCount + "\n窗口长度：" + window.text.length
              } finally { document.close() }
            }
            "耗时：" + elapsed + " ms\n" + report
          }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          state.engineReport = "测试失败：" + failure.javaClass.simpleName + ": " + failure.message
        } finally { state.engineRunning = false }
      }
    }) { Text(if (state.engineRunning) "运行中…" else "运行 16 MiB Piece Tree 测试") }
    Text(state.engineReport, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
  }
}

@Composable
private fun ToolButton(label: String, description: String, onClick: () -> Unit) {
  IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
    Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
  }
}

@Composable
private fun Rule() {
  Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
}

private val EDITOR_SAMPLE = """
// ZeroStudio Editor Core interactive workspace
// SoraCodeEditor remains the editing surface for this host.

class EditorCoreSample {
    fun editAndInspect(): String {
        val message = "Compose IDE workspace"
        return message
    }
}
""".trimIndent()

private val GRADLE_SAMPLE = """
plugins {
    id("com.android.application")
    id("kotlin-android")
}
android {
    namespace = "com.zerostudio.idea.editorcore.app"
    buildFeatures { compose = true }
}
""".trimIndent()

private val MANIFEST_SAMPLE = """
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:allowBackup="false" android:label="ZeroStudio Editor Core Lab" />
</manifest>
""".trimIndent()

private val README_SAMPLE = """
# ZeroStudio Editor Core

Independent Compose host for validating editor-core modules.

- Sora-compatible editing surface
- Piece Tree large-document test
- Adaptive IDE workspace shell
""".trimIndent()
