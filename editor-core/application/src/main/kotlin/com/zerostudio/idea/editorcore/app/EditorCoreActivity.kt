package com.zerostudio.idea.editorcore.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextSelectionColors
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.zerostudio.idea.editor.api.ZeroEditor
import com.zerostudio.idea.editor.api.ZeroEditorSettings
import com.zerostudio.idea.editorcore.app.actions.ActionRuntimePanel
import com.zerostudio.idea.editorcore.app.actions.EditorAppMenuBar
import com.zerostudio.idea.editorcore.app.actions.EditorAppMenuRuntime
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.subscribeEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.UUID

internal data class IdeFile(
    val key: String,
    val name: String,
    val path: String,
    val badge: String,
    val initialText: String = "",
    val sourceUri: Uri? = null,
)

internal enum class LeftTool { PROJECT, COMMIT, BRANCHES }
internal enum class RightTool { AI, PULL_REQUESTS, PIPELINES }
internal enum class BottomTool { BUILD, GIT, LOGCAT, TERMINAL, PROBLEMS, EDITOR, ACTIONS }

internal class IdeState : Closeable {
    val files = mutableStateListOf(
        IdeFile("sample:EditorCoreActivity.kt", "EditorCoreActivity.kt", "editor-core/application/src/main/kotlin/.../EditorCoreActivity.kt", "K", EDITOR_SAMPLE),
        IdeFile("sample:build.gradle.kts", "build.gradle.kts", "editor-core/application/build.gradle.kts", "G", GRADLE_SAMPLE),
        IdeFile("sample:README.md", "README.md", "editor-core/application/README.md", "T", README_SAMPLE),
    )

    private val texts = mutableStateMapOf<String, String>().apply {
        files.forEach { put(it.key, it.initialText) }
    }
    private val dirtyKeys = mutableStateSetOf<String>()
    private val documentRevisions = mutableStateMapOf<String, Long>()
    private val editorUnsubscribers = HashMap<ZeroEditor, () -> Unit>()

    var selectedKey by mutableStateOf(files.first().key)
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
    var searchStatus by mutableStateOf("")
    var statusMessage by mutableStateOf("ZeroEditor 已就绪")
    var commitMessage by mutableStateOf("")
    var openFileRequest by mutableStateOf(0)
    var openFileConsumedRequest by mutableStateOf(0)
    var saveFileRequest by mutableStateOf(0)
    var saveFileConsumedRequest by mutableStateOf(0)
    var pendingSaveFileKey by mutableStateOf<String?>(null)
    var editorReport by mutableStateOf("当前文档由 Sora Content 管理，编辑、撤销和布局均由 ZeroEditor 提供。")
    var currentEditor by mutableStateOf<ZeroEditor?>(null)
        private set
    private var activeEditorKey by mutableStateOf<String?>(null)
    var activeLineCount by mutableStateOf(1)
        private set
    var activeCharacterCount by mutableStateOf(0)
        private set

    val staged = mutableStateMapOf("EditorCoreActivity.kt" to false, "build.gradle.kts" to false)
    val current: IdeFile get() = files.firstOrNull { it.key == selectedKey } ?: files.first()

    fun textFor(file: IdeFile): String =
        currentEditor?.takeIf { activeEditorKey == file.key }?.text?.toString()
            ?: texts[file.key]
            ?: file.initialText

    fun editorFor(file: IdeFile): ZeroEditor? =
        currentEditor?.takeIf { activeEditorKey == file.key }

    fun lineCountFor(file: IdeFile): Int =
        if (activeEditorKey == file.key) activeLineCount else (texts[file.key] ?: file.initialText).lineSequence().count()

    fun characterCountFor(file: IdeFile): Int =
        if (activeEditorKey == file.key) activeCharacterCount else (texts[file.key] ?: file.initialText).length

    fun isDirty(file: IdeFile): Boolean = file.key in dirtyKeys

    fun revisionFor(file: IdeFile): Long = documentRevisions[file.key] ?: 0L

    fun attachEditor(file: IdeFile, editor: ZeroEditor) {
        if (currentEditor !== editor || activeEditorKey != file.key) {
            currentEditor = editor
            activeEditorKey = file.key
            activeLineCount = editor.text.lineCount
            activeCharacterCount = editor.text.length
        }
        if (editor !in editorUnsubscribers) {
            val subscription = editor.subscribeEvent<ContentChangeEvent> { _, _ ->
                captureEditorText(file, editor)
            }
            editorUnsubscribers[editor] = { subscription.unsubscribe() }
        }
    }

    fun captureEditorText(file: IdeFile, editor: ZeroEditor) {
        if (currentEditor !== editor || activeEditorKey != file.key) return
        dirtyKeys.add(file.key)
        documentRevisions[file.key] = Math.incrementExact(revisionFor(file))
        activeLineCount = editor.text.lineCount
        activeCharacterCount = editor.text.length
    }

    fun detachEditor(editor: ZeroEditor) {
        if (currentEditor !== editor) return
        val key = activeEditorKey
        if (key != null && files.any { it.key == key }) {
            texts[key] = editor.text.toString()
        }
        currentEditor = null
        activeEditorKey = null
        activeLineCount = 1
        activeCharacterCount = 0
    }

    fun releaseEditor(editor: ZeroEditor) {
        editorUnsubscribers.remove(editor)?.invoke()
        detachEditor(editor)
        editor.release()
    }

    fun addOpenedFile(uri: Uri, name: String, text: String) {
        val existing = files.firstOrNull { it.sourceUri == uri }
        val key = "uri:$uri:${UUID.randomUUID()}"
        if (existing != null) {
            files.remove(existing)
            texts.remove(existing.key)
            dirtyKeys.remove(existing.key)
            documentRevisions.remove(existing.key)
        }
        val file = IdeFile(
            key = key,
            name = name,
            path = uri.toString(),
            badge = name.substringAfterLast('.', "F").take(1).uppercase(),
            initialText = text,
            sourceUri = uri,
        )
        files.add(file)
        texts[key] = text
        documentRevisions[key] = 0L
        selectedKey = key
    }

    fun attachSourceUri(fileKey: String, uri: Uri): IdeFile? {
        val index = files.indexOfFirst { it.key == fileKey }
        if (index < 0) return null
        val updated = files[index].copy(path = uri.toString(), sourceUri = uri)
        files[index] = updated
        selectedKey = fileKey
        return updated
    }

    fun markSaved(file: IdeFile, text: String, savedRevision: Long) {
        if (revisionFor(file) == savedRevision) {
            val activeEditor = editorFor(file)
            if (activeEditor == null) {
                texts[file.key] = text
                dirtyKeys.remove(file.key)
            } else if (activeEditor.text.toString() == text) {
                dirtyKeys.remove(file.key)
            } else {
                dirtyKeys.add(file.key)
            }
        } else {
            dirtyKeys.add(file.key)
        }
        statusMessage = "已保存 ${file.name}（${text.toByteArray(Charsets.UTF_8).size} B）"
    }

    override fun close() {
        editorUnsubscribers.keys.toList().forEach { editor ->
            runCatching { releaseEditor(editor) }
        }
        currentEditor?.let { editor -> runCatching { releaseEditor(editor) } }
        editorUnsubscribers.values.forEach { unsubscribe -> runCatching { unsubscribe() } }
        editorUnsubscribers.clear()
        currentEditor = null
        activeEditorKey = null
    }
}

class EditorCoreActivity : ComponentActivity() {
    private lateinit var menuRuntime: EditorAppMenuRuntime
    private lateinit var ideState: IdeState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        menuRuntime = EditorAppMenuRuntime("editor-app-${System.identityHashCode(this)}")
        ideState = IdeState()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.surface) {
                    IdeEditorAdaptiveScreen(ideState, menuRuntime)
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            if (::ideState.isInitialized) ideState.close()
            if (::menuRuntime.isInitialized) menuRuntime.close()
        } finally {
            super.onDestroy()
        }
    }
}

@Composable
private fun IdeEditorAdaptiveScreen(state: IdeState, menuRuntime: EditorAppMenuRuntime) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val fileKey = state.pendingSaveFileKey
        state.pendingSaveFileKey = null
        if (uri != null && fileKey != null) {
            val persistableFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, persistableFlags) }
                .recoverCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            state.attachSourceUri(fileKey, uri)
            scope.launch { saveActiveDocument(context, state) }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val persistableFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, persistableFlags) }
            .recoverCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        scope.launch {
            state.statusMessage = "正在打开文件…"
            try {
                val loaded = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法读取所选文件")
                }
                val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: "untitled.txt"
                state.addOpenedFile(uri, name, loaded)
                state.statusMessage = "已打开 $name"
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                state.statusMessage = "打开失败：${failure.javaClass.simpleName}: ${failure.message}"
            }
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.openFileRequest }.collect { requested ->
            while (state.openFileConsumedRequest < requested) {
                state.openFileConsumedRequest += 1
                openLauncher.launch(arrayOf("text/*", "*/*"))
            }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.saveFileRequest }.collect { requested ->
            while (state.saveFileConsumedRequest < requested) {
                state.saveFileConsumedRequest += 1
                val file = state.current
                if (file.sourceUri == null) {
                    state.pendingSaveFileKey = file.key
                    createDocumentLauncher.launch(file.name)
                } else {
                    saveActiveDocument(context, state)
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 840.dp
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = { TopChrome(state, expanded, menuRuntime) },
            bottomBar = { Box(Modifier.navigationBarsPadding()) { BottomTools(state, menuRuntime) } },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (expanded && state.leftExpanded) {
                    LeftDrawer(state, Modifier.width(230.dp).fillMaxHeight())
                }
                Column(Modifier.weight(1f).fillMaxSize()) {
                    EditorTabs(state)
                    EditorCanvas(state, expanded, Modifier.weight(1f).fillMaxWidth())
                }
                if (expanded && state.rightExpanded) {
                    RightDrawer(state, Modifier.width(230.dp).fillMaxHeight())
                }
            }
        }
        AnimatedVisibility(!expanded && state.leftOpen, Modifier.fillMaxSize()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                LeftDrawer(state, Modifier.fillMaxSize())
            }
        }
        AnimatedVisibility(!expanded && state.rightOpen, Modifier.fillMaxSize()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                RightDrawer(state, Modifier.fillMaxSize())
            }
        }
    }
}

private suspend fun saveActiveDocument(context: android.content.Context, state: IdeState) {
    val file = state.current
    val text = state.editorFor(file)?.text?.toString() ?: state.textFor(file)
    val savedRevision = state.revisionFor(file)
    val uri = file.sourceUri
    if (uri == null) {
        state.statusMessage = "该示例文件没有可写入的文件 URI"
        return
    }
    state.statusMessage = "正在保存 ${file.name}…"
    try {
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入目标文件")
        }
        state.markSaved(file, text, savedRevision)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        state.statusMessage = "保存失败：${failure.javaClass.simpleName}: ${failure.message}"
    }
}

@Composable
private fun TopChrome(state: IdeState, expanded: Boolean, menuRuntime: EditorAppMenuRuntime) {
    val editor = state.editorFor(state.current)
    val settings = remember { ZeroEditorSettings() }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
        Column {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolButton("☰", "项目工具窗") { if (expanded) state.leftExpanded = !state.leftExpanded else state.leftOpen = true }
                Box(Modifier.weight(1f)) { EditorAppMenuBar(state, expanded, menuRuntime) }
                ToolButton("☰", "协作工具窗") { if (expanded) state.rightExpanded = !state.rightExpanded else state.rightOpen = true }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolButton("📂", "打开文件") { state.openFileRequest++ }
                ToolButton("↶", "撤销") { editor?.undo() }
                ToolButton("↷", "重做") { editor?.redo() }
                ToolButton("▣", "保存") { state.saveFileRequest++ }
                ToolButton("≡", "自动换行") {
                    editor?.applySettings(settings.copy(wordWrap = !editor.isWordwrap))
                }
                ToolButton("⌕", "搜索") {
                    state.searchVisible = !state.searchVisible
                    if (!state.searchVisible) {
                        editor?.searchController?.stop()
                        state.searchStatus = ""
                    }
                }
            }
            AnimatedVisibility(state.searchVisible) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = state.search,
                        onValueChange = { query ->
                            state.search = query
                            if (query.isBlank()) {
                                editor?.searchController?.stop()
                                state.searchStatus = ""
                            } else {
                                editor?.searchController?.search(query, caseInsensitive = true)
                                state.searchStatus = "${editor?.searchController?.matchedPositionCount ?: 0} matches"
                            }
                        },
                        modifier = Modifier.weight(1f).padding(8.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    )
                    ToolButton("↓", "下一个匹配") {
                        val found = editor?.searchController?.next() == true
                        state.searchStatus = if (found) "${editor?.searchController?.matchedPositionCount ?: 0} matches" else "无匹配"
                    }
                    ToolButton("×", "关闭搜索") {
                        state.searchVisible = false
                        editor?.searchController?.stop()
                        state.searchStatus = ""
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorTabs(state: IdeState) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState())) {
        state.files.forEach { file ->
            val selected = file.key == state.selectedKey
            val dirty = state.isDirty(file)
            Column(
                Modifier.widthIn(min = 112.dp)
                    .background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { state.selectedKey = file.key },
            ) {
                Text(if (dirty) "${file.name} *" else file.name, Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer))
            }
        }
    }
}

@Composable
private fun EditorCanvas(state: IdeState, expanded: Boolean, modifier: Modifier = Modifier) {
    val file = state.current
    val selectionColors = LocalTextSelectionColors.current
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(file.path, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${state.lineCountFor(file)}L · ${state.characterCountFor(file)} chars" + if (state.isDirty(file)) " · 未保存" else "",
                style = MaterialTheme.typography.labelSmall)
        }
        androidx.compose.runtime.key(file.key) {
            AndroidView(
                factory = { viewContext ->
                    ZeroEditor(viewContext).apply {
                        applySettings(ZeroEditorSettings())
                        setThemeColors(
                            isDarkMode = colorScheme.surface.luminance() < 0.5f,
                            selectionColors = selectionColors,
                            colorScheme = colorScheme,
                        )
                        setText(state.textFor(file))
                        state.attachEditor(file, this)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                update = { editor ->
                    state.attachEditor(file, editor)
                },
                onRelease = state::releaseEditor,
            )
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(state.statusMessage, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("ZeroEditor · Sora Content", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!expanded) {
            val symbols = listOf("{", "}", "(", ")", "[", "]", "=", ".", ",", ":", ";", "\"", "'", "/", "//", "+", "-", "*", "->")
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .horizontalScroll(rememberScrollState()).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                symbols.forEach { symbol ->
                    Text(
                        symbol,
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { state.editorFor(file)?.commitText(symbol) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun LeftDrawer(state: IdeState, modifier: Modifier = Modifier) {
    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("项目", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            ToolButton("×", "关闭项目工具窗") {
                state.leftOpen = false
                state.leftExpanded = false
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LeftTool.entries.forEach { tool ->
                FilterChip(state.leftTool == tool, { state.leftTool = tool }, label = { Text(tool.name) })
            }
        }
        when (state.leftTool) {
            LeftTool.PROJECT -> state.files.forEach { file ->
                Text(file.name, Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .background(if (file.key == state.selectedKey) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable {
                        state.selectedKey = file.key
                        state.leftOpen = false
                    }.padding(9.dp), style = MaterialTheme.typography.bodySmall)
            }
            LeftTool.COMMIT -> {
                OutlinedTextField(state.commitMessage, { state.commitMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("提交说明") })
                Text("Git 服务尚未连接", style = MaterialTheme.typography.bodySmall)
            }
            LeftTool.BRANCHES -> Text("Git 仓库尚未连接", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RightDrawer(state: IdeState, modifier: Modifier = Modifier) {
    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("工具窗", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            ToolButton("×", "关闭协作工具窗") {
                state.rightOpen = false
                state.rightExpanded = false
            }
        }
        RightTool.entries.forEach { tool ->
            FilterChip(state.rightTool == tool, { state.rightTool = tool }, label = { Text(tool.name) })
        }
        Text(when (state.rightTool) {
            RightTool.AI -> "AI 助手待连接"
            RightTool.PULL_REQUESTS -> "代码托管平台待连接"
            RightTool.PIPELINES -> "CI/CD 数据源待连接"
        }, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EditorPanel(state: IdeState) {
    val file = state.current
    val editor = state.editorFor(file)
    Column(
        Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("ZeroEditor Runtime", style = MaterialTheme.typography.titleSmall)
        Text("Document: ${file.name}", style = MaterialTheme.typography.bodySmall)
        Text(
            "Lines: ${state.lineCountFor(file)} · Characters: ${state.characterCountFor(file)}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Dirty: ${state.isDirty(file)} · Word wrap: ${editor?.isWordwrap == true}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Undo: ${editor?.canUndo() == true} · Redo: ${editor?.canRedo() == true}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BottomTools(state: IdeState, menuRuntime: EditorAppMenuRuntime) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp) {
        Column {
            AnimatedVisibility(state.bottomExpanded) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${state.bottomTool} · ZeroStudio", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        ToolButton("−", "收起工具窗") { state.bottomExpanded = false }
                    }
                    when (state.bottomTool) {
                        BottomTool.ACTIONS -> ActionRuntimePanel(menuRuntime)
                        BottomTool.EDITOR -> EditorPanel(state)
                        else -> Text("${state.bottomTool} 数据源尚未连接", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                BottomTool.entries.forEach { tool ->
                    FilterChip(state.bottomTool == tool, {
                        state.bottomTool = tool
                        state.bottomExpanded = true
                    }, label = { Text(tool.name) })
                }
            }
        }
    }
}

@Composable
private fun ToolButton(label: String, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

private val EDITOR_SAMPLE = """
// ZeroStudio editor is powered by ZeroEditor.
class EditorCoreSample {
    fun greet(name: String): String {
        return "Hello, ${'$'}name!"
    }
}
""".trimIndent()

private val GRADLE_SAMPLE = """
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.zerostudio.idea.editorcore.app"
}
""".trimIndent()

private val README_SAMPLE = """
# ZeroStudio Editor Core

The Activity hosts ZeroEditor directly. Sora Content owns the live editable buffer,
selection, undo/redo, search and rendering lifecycle.
""".trimIndent()
