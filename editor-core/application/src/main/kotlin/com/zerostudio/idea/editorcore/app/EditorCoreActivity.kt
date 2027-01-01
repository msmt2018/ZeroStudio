package com.zerostudio.idea.editorcore.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import android.os.Build
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutModifier
import com.zerostudio.idea.shortcuts.core.ShortcutKey
import com.zerostudio.idea.shortcuts.core.Shortcut
import io.github.rosemoe.sora.lang.completion.snippet.parser.CodeSnippetParser
import com.zerostudio.idea.editor.api.ZeroEditorTextTransform
import com.zerostudio.idea.editor.api.ZeroEditorCommand
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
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
import com.zerostudio.idea.editor.api.ZeroEditorDiagnosticSeverity
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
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
import io.github.rosemoe.sora.event.PublishSearchResultEvent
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
    private val bookmarkLinesByFile = mutableStateMapOf<String, List<Int>>()
    private val foldRangesByFile = mutableStateMapOf<String, List<Pair<Int, Int>>>()
    private val editorUnsubscribers = HashMap<ZeroEditor, () -> Unit>()
    private val editorDocumentKeys = java.util.IdentityHashMap<ZeroEditor, String>()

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
    var replaceText by mutableStateOf("")
    var gotoLineInput by mutableStateOf("")
    var searchWholeWord by mutableStateOf(false)
    var searchRegex by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var colorPreviewEnabled by mutableStateOf(false)
    var editorSettings by mutableStateOf(ZeroEditorSettings())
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
        val previousEditor = currentEditor
        val previousKey = activeEditorKey
        if (previousEditor != null && previousEditor !== editor && previousKey != null) {
            snapshotEditor(previousKey, previousEditor)
        }
        editorDocumentKeys[editor] = file.key
        if (currentEditor !== editor || activeEditorKey != file.key) {
            currentEditor = editor
            activeEditorKey = file.key
            activeLineCount = editor.text.lineCount
            activeCharacterCount = editor.text.length
            bookmarkLinesByFile[file.key].orEmpty().forEach { line ->
                if (line in 0 until editor.text.lineCount) editor.bookmarks.add(line)
            }
            foldRangesByFile[file.key].orEmpty().forEach { (startLine, endLine) ->
                if (startLine >= 0 && endLine > startLine && endLine < editor.text.lineCount) {
                    editor.foldLines(startLine, endLine)
                }
            }
        }
        if (editor !in editorUnsubscribers) {
            val contentSubscription = editor.subscribeEvent<ContentChangeEvent> { _, _ ->
                captureEditorText(file, editor)
            }
            val searchSubscription = editor.subscribeEvent<PublishSearchResultEvent> { _, _ ->
                if (currentEditor === editor && activeEditorKey == file.key) {
                    searchStatus = "${editor.searchController.matchedPositionCount} matches"
                }
            }
            editorUnsubscribers[editor] = {
                contentSubscription.unsubscribe()
                searchSubscription.unsubscribe()
            }
            registerEditorCommands(file, editor)
        }
    }

    fun captureEditorText(file: IdeFile, editor: ZeroEditor) {
        if (currentEditor !== editor || activeEditorKey != file.key) return
        dirtyKeys.add(file.key)
        documentRevisions[file.key] = Math.incrementExact(revisionFor(file))
        activeLineCount = editor.text.lineCount
        activeCharacterCount = editor.text.length
    }

    private fun registerEditorCommands(file: IdeFile, editor: ZeroEditor) {
        val applicationScope = ShortcutScope.application("com.zerostudio.editorcore")
        val projectScope = ShortcutScope.project(applicationScope, "activity")
        val editorScope = ShortcutScope.editor(projectScope, file.key)
        editor.commandRegistry.register(
            ZeroEditorCommand(
                id = "editor.save",
                execute = { saveFileRequest += 1 },
            ),
        )
        editor.commandRegistry.register(
            ZeroEditorCommand(
                id = "editor.search",
                execute = { searchVisible = !searchVisible },
            ),
        )
        editor.commandRegistry.registerShortcut(
            "editor.save",
            Shortcut(
                listOf(ShortcutStroke(ShortcutKey.S, setOf(ShortcutModifier.CTRL))),
                editorScope,
            ),
        )
        editor.commandRegistry.registerShortcut(
            "editor.search",
            Shortcut(
                listOf(ShortcutStroke(ShortcutKey.F, setOf(ShortcutModifier.CTRL))),
                editorScope,
            ),
        )
        editor.setHostKeyEventHandler { event ->
            event.action == android.view.KeyEvent.ACTION_DOWN &&
                event.repeatCount == 0 &&
                editor.commandRegistry.dispatch(event, editorScope)
        }
    }

    private fun snapshotEditor(key: String, editor: ZeroEditor) {
        if (!files.any { it.key == key }) return
        texts[key] = editor.text.toString()
        bookmarkLinesByFile[key] = editor.bookmarks.lines
        foldRangesByFile[key] = editor.foldingModel.ranges().map { it.startLine to it.endLine }
    }

    fun detachEditor(editor: ZeroEditor) {
        val key = editorDocumentKeys.remove(editor)
            ?: activeEditorKey?.takeIf { currentEditor === editor }
        if (key != null) snapshotEditor(key, editor)
        if (currentEditor !== editor) return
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

    fun addOpenedFile(uri: Uri, name: String, text: String): Boolean {
        val existing = files.firstOrNull { it.sourceUri == uri }
        if (existing != null && isDirty(existing)) {
            statusMessage = "文件已有未保存修改，未覆盖当前标签：${existing.name}"
            return false
        }
        val key = existing?.key ?: "uri:$uri:${UUID.randomUUID()}"
        if (existing != null) {
            val index = files.indexOf(existing)
            files[index] = existing.copy(name = name, path = uri.toString(), initialText = text)
            bookmarkLinesByFile.remove(existing.key)
            foldRangesByFile.remove(existing.key)
        }
        val file = IdeFile(
            key = key,
            name = name,
            path = uri.toString(),
            badge = name.substringAfterLast('.', "F").take(1).uppercase(),
            initialText = text,
            sourceUri = uri,
        )
        if (existing == null) files.add(file) else files[files.indexOfFirst { it.key == key }] = file
        texts[key] = text
        documentRevisions[key] = 0L
        if (activeEditorKey == key) currentEditor?.setText(text)
        dirtyKeys.remove(key)
        documentRevisions[key] = 0L
        selectedKey = key
        return true
    }

    fun closeFile(file: IdeFile): Boolean {
        if (files.size <= 1) {
            statusMessage = "至少保留一个编辑器标签"
            return false
        }
        if (isDirty(file)) {
            statusMessage = "请先保存 ${file.name}，再关闭标签"
            return false
        }
        val index = files.indexOfFirst { it.key == file.key }
        if (index < 0) return false
        files.removeAt(index)
        texts.remove(file.key)
        dirtyKeys.remove(file.key)
        documentRevisions.remove(file.key)
        bookmarkLinesByFile.remove(file.key)
        foldRangesByFile.remove(file.key)
        if (selectedKey == file.key) {
            selectedKey = files[index.coerceAtMost(files.lastIndex)].key
        }
        return true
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
        editorDocumentKeys.clear()
        currentEditor = null
        activeEditorKey = null
    }
}

class EditorCoreActivity : ComponentActivity() {
    private lateinit var menuRuntime: EditorAppMenuRuntime
    private lateinit var ideState: IdeState
    private lateinit var settingsStore: EditorSettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        menuRuntime = EditorAppMenuRuntime("editor-app-${System.identityHashCode(this)}")
        ideState = IdeState()
        settingsStore = EditorSettingsStore(this)
        ideState.editorSettings = settingsStore.load()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(this)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(this)
                darkTheme -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize().statusBarsPadding(), color = MaterialTheme.colorScheme.surface) {
                    IdeEditorAdaptiveScreen(ideState, menuRuntime, settingsStore)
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
private fun IdeEditorAdaptiveScreen(state: IdeState, menuRuntime: EditorAppMenuRuntime, settingsStore: EditorSettingsStore) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(state.editorSettings) { settingsStore.save(state.editorSettings) }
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
                    context.contentResolver.openInputStream(uri)?.use(::readBoundedUtf8)
                        ?: error("无法读取所选文件")
                }
                val name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: "untitled.txt"
                if (state.addOpenedFile(uri, name, loaded)) {
                    state.statusMessage = "已打开 $name"
                }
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

private fun readBoundedUtf8(input: java.io.InputStream): String {
    val maximumBytes = 16 * 1024 * 1024
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= maximumBytes) {
            "文件超过当前编辑器的 16 MiB 安全打开上限"
        }
        output.write(buffer, 0, count)
    }
    return output.toString(Charsets.UTF_8.name())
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
    val settings = state.editorSettings
    LaunchedEffect(editor, state.search, state.searchWholeWord, state.searchRegex) {
        if (state.search.isNotBlank()) {
            runCatching {
                editor?.searchController?.search(
                    state.search,
                    caseInsensitive = true,
                    wholeWord = state.searchWholeWord,
                    regularExpression = state.searchRegex,
                )
            }.onFailure { state.searchStatus = "搜索表达式错误：${it.message}" }
        }
    }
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
                    if (editor != null) {
                        val updated = settings.copy(wordWrap = !editor.isWordwrap)
                        state.editorSettings = updated
                        editor.applySettings(updated)
                    }
                }
                ToolButton("⌕", "搜索与替换") {
                    state.searchVisible = !state.searchVisible
                    if (!state.searchVisible) {
                        editor?.searchController?.stop()
                        state.searchStatus = ""
                    }
                }
                ToolButton("⚙", "编辑器设置") { state.showSettings = true }
                ToolButton("★", "切换当前行书签") {
                    editor?.let { active ->
                        active.bookmarks.toggle(active.cursor.leftLine)
                        state.statusMessage = "书签：${active.bookmarks.size}"
                    }
                }
                ToolButton("⌄", "下一个书签") {
                    state.statusMessage = if (editor?.bookmarks?.goToNext() == true) "已跳转到下一个书签" else "没有下一个书签"
                }
            }
            AnimatedVisibility(state.searchVisible) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = state.search,
                            onValueChange = { query ->
                                state.search = query
                                if (query.isBlank()) {
                                    editor?.searchController?.stop()
                                    state.searchStatus = ""
                                } else {
                                    runCatching {
                                        editor?.searchController?.search(
                                            query,
                                            caseInsensitive = true,
                                            wholeWord = state.searchWholeWord,
                                            regularExpression = state.searchRegex,
                                        )
                                    }.onFailure { state.searchStatus = "搜索表达式错误：${it.message}" }
                                }
                            },
                            modifier = Modifier.weight(1f).padding(8.dp),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        )
                        ToolButton("↑", "上一个匹配") {
                            state.searchStatus = if (editor?.searchController?.previous() == true) "上一个匹配" else "无匹配"
                        }
                        ToolButton("↓", "下一个匹配") {
                            state.searchStatus = if (editor?.searchController?.next() == true) "下一个匹配" else "无匹配"
                        }
                        ToolButton("×", "关闭搜索") {
                            state.searchVisible = false
                            editor?.searchController?.stop()
                            state.searchStatus = ""
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = state.replaceText,
                            onValueChange = { state.replaceText = it },
                            modifier = Modifier.weight(1f).padding(8.dp),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                            decorationBox = { inner ->
                                if (state.replaceText.isEmpty()) Text("替换为", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                inner()
                            },
                        )
                        FilterChip(state.searchWholeWord, {
                            state.searchWholeWord = it
                            if (state.search.isNotBlank()) editor?.searchController?.search(state.search, true, it, state.searchRegex)
                        }, label = { Text("整词") })
                        FilterChip(state.searchRegex, {
                            state.searchRegex = it
                            if (state.search.isNotBlank()) {
                                runCatching { editor?.searchController?.search(state.search, true, state.searchWholeWord, it) }
                                    .onFailure { state.searchStatus = "正则表达式错误" }
                            }
                        }, label = { Text("正则") })
                        ToolButton("替换", "替换当前匹配") {
                            state.searchStatus = if (editor?.searchController?.replaceCurrent(state.replaceText) == true) "已替换当前匹配" else "没有可替换的匹配"
                        }
                        ToolButton("全部", "替换全部匹配") {
                            state.searchStatus = if (editor?.searchController?.replaceAll(state.replaceText) == true) "已提交全部替换" else "没有可替换的匹配"
                        }
                    }
                    Text(state.searchStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (state.showSettings) {
            EditorSettingsDialog(
                settings = state.editorSettings,
                onDismiss = { state.showSettings = false },
                onApply = { state.editorSettings = it },
            )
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
                    .background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (dirty) "${file.name} *" else file.name,
                        Modifier.weight(1f).clickable { state.selectedKey = file.key }.padding(start = 10.dp, top = 9.dp, bottom = 9.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ToolButton("×", "关闭 ${file.name}") { state.closeFile(file) }
                }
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
                        applySettings(state.editorSettings)
                        setThemeColors(
                            isDarkMode = colorScheme.surface.luminance() < 0.5f,
                            selectionColors = selectionColors,
                            colorScheme = colorScheme,
                        )
                        setText(state.textFor(file))
                        setColorPreviewsEnabled(state.colorPreviewEnabled)
                        state.attachEditor(file, this)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                update = { editor ->
                    state.attachEditor(file, editor)
                    editor.applySettings(state.editorSettings)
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
        Text(
            "Cursor: ${(editor?.cursor?.leftLine ?: 0) + 1}:${(editor?.cursor?.left()?.column ?: 0) + 1}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Bookmarks: ${editor?.bookmarks?.size ?: 0} · Diagnostics: ${editor?.diagnosticController?.diagnostics()?.size ?: 0}", style = MaterialTheme.typography.bodySmall)
        Text("Git markers: ${editor?.gitLineMarkers?.size ?: 0} · Folded: ${editor?.foldingGutter?.collapsedLines?.size ?: 0}", style = MaterialTheme.typography.bodySmall)
        Text(
            "Multi-cursor: ${if (editor?.isMultiCursorAvailable == true) "available" else "not available in ZeroEditor runtime"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("⧉", "复制当前行或选中行") { editor?.editingActions?.copyCurrentOrSelectedLines() }
            ToolButton("＋", "复制当前行") { editor?.editingActions?.duplicateCurrentLine() }
            ToolButton("−", "删除当前行") { editor?.editingActions?.deleteCurrentLine() }
            ToolButton("⇥", "缩进") { editor?.editingActions?.indentCurrentOrSelectedLines() }
            ToolButton("⇤", "减少缩进") { editor?.editingActions?.unindentCurrentOrSelectedLines() }
            ToolButton("↑", "上移当前行") { editor?.lineActions?.moveCurrentLineUp() }
            ToolButton("↓", "下移当前行") { editor?.lineActions?.moveCurrentLineDown() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("★", "上一个书签") { editor?.bookmarks?.goToPrevious() }
            ToolButton("☆", "下一个书签") { editor?.bookmarks?.goToNext() }
            ToolButton("折", "折叠选中行范围") {
                if (editor != null) {
                    val selection = editor.cursorRange
                    val start = editor.text.indexer.getCharPosition(selection.startIndex)
                    val end = editor.text.indexer.getCharPosition(selection.endIndex)
                    val endLine = if (end.line > start.line && end.column == 0) end.line - 1 else end.line
                    state.statusMessage = if (endLine > start.line && editor.foldLines(start.line, endLine)) "已折叠第 ${start.line + 1}–${endLine + 1} 行" else "请先选择至少两行"
                }
            }
            ToolButton("展开", "展开所有代码块") { editor?.clearFolds() }
            ToolButton("彩色", "切换颜色预览") {
                if (editor != null) {
                    state.colorPreviewEnabled = !state.colorPreviewEnabled
                    editor.setColorPreviewsEnabled(state.colorPreviewEnabled)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.gotoLineInput,
                onValueChange = { state.gotoLineInput = it.filter(Char::isDigit).take(8) },
                modifier = Modifier.width(100.dp),
                singleLine = true,
                label = { Text("行号") },
            )
            ToolButton("跳转", "跳转到指定行") {
                val line = state.gotoLineInput.toIntOrNull()
                state.statusMessage = if (line != null && editor?.editingActions?.goToLine(line) == true) "已跳转到第 $line 行" else "行号超出文档范围"
            }
            ToolButton("格式化", "格式化当前文档") {
                state.statusMessage = if (editor?.formatCodeAsync() == true) "已启动格式化" else "当前语言未提供格式化器"
            }
            ToolButton("排序", "按字母升序排列选中行") {
                state.statusMessage = if (editor?.editingActions?.sortCurrentOrSelectedLines() == true) "已排序选中行" else "请先选择多行"
            }
        }
        Text("Language: ${editor?.editorLanguage?.javaClass?.simpleName ?: "未初始化"} · Formatter: ${editor?.hasFormatter() == true}", style = MaterialTheme.typography.labelSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("fun", "插入 Kotlin 函数模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("fun ${'$'}{1:name}() {\n    ${'$'}{0}\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\n    ${'$'}{0}\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\n    ${'$'}{0}\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\n    ${'$'}{0}\n} catch (e: Exception) {\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp).semantics { contentDescription = description }) {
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:item} in ${')
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{2:items}) {\\n    ${')
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:item} in ${')
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{2:items}) {\\n    ${')
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:condition}) {\\n    ${')
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{1:name}() {\\n    ${')
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
}{0}\\n}"))
            }
            ToolButton("if", "插入条件语句模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("if (${'$'}{1:condition}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("for", "插入循环模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("for (${'$'}{1:item} in ${'$'}{2:items}) {\\n    ${'$'}{0}\\n}"))
            }
            ToolButton("try", "插入异常处理模板") {
                editor?.snippets?.insert(CodeSnippetParser.parse("try {\\n    ${'$'}{0}\\n} catch (e: Exception) {\\n}"))
            }
            ToolButton("Tab→", "下一个代码片段占位符") { editor?.snippets?.nextTabStop() }
            ToolButton("Tab←", "上一个代码片段占位符") { editor?.snippets?.previousTabStop() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("大写", "将选中文本转换为大写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.UPPERCASE) }
            ToolButton("小写", "将选中文本转换为小写") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.LOWERCASE) }
            ToolButton("反转", "反转选中文本") { editor?.editingActions?.transformSelectedText(ZeroEditorTextTransform.REVERSE) }
        }
        Text("Buffer: Sora Content · Host: ZeroEditor", style = MaterialTheme.typography.labelSmall)
        Text(state.editorReport, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiagnosticsPanel(state: IdeState) {
    val editor = state.editorFor(state.current)
    val diagnostics = editor?.diagnosticController?.diagnostics().orEmpty()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Problems · ${diagnostics.size}", style = MaterialTheme.typography.titleSmall)
        if (diagnostics.isEmpty()) {
            Text("当前文档没有已发布的诊断。分析结果可通过 ZeroEditor.diagnosticController.setDiagnostics() 接入。", style = MaterialTheme.typography.bodySmall)
        } else {
            diagnostics.take(200).forEach { diagnostic ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val position = editor?.text?.indexer?.getCharPosition(diagnostic.startIndex)
                            if (position != null) editor.setSelection(position.line, position.column)
                        }.padding(vertical = 4.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> "E"
                            ZeroEditorDiagnosticSeverity.WARNING -> "W"
                            ZeroEditorDiagnosticSeverity.TYPO -> "T"
                            ZeroEditorDiagnosticSeverity.NONE -> "I"
                        },
                        color = when (diagnostic.severity) {
                            ZeroEditorDiagnosticSeverity.ERROR -> MaterialTheme.colorScheme.error
                            ZeroEditorDiagnosticSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(diagnostic.briefMessage.toString(), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun EditorSettingsDialog(
    settings: ZeroEditorSettings,
    onDismiss: () -> Unit,
    onApply: (ZeroEditorSettings) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZeroEditor 设置") },
        text = {
            Column(
                Modifier.height(440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditorSettingToggle("显示行号", draft.showLineNumbers) { draft = draft.copy(showLineNumbers = it) }
                EditorSettingToggle("显示 Minimap", draft.showMinimap) { draft = draft.copy(showMinimap = it) }
                EditorSettingToggle("自动换行", draft.wordWrap) { draft = draft.copy(wordWrap = it) }
                EditorSettingToggle("Sticky Scroll", draft.stickyScroll) { draft = draft.copy(stickyScroll = it) }
                EditorSettingToggle("自动缩进", draft.autoIndent) { draft = draft.copy(autoIndent = it) }
                EditorSettingToggle("自动补全括号", draft.autoClosingBrackets) { draft = draft.copy(autoClosingBrackets = it) }
                EditorSettingToggle("显示空白字符", draft.renderWhitespace) { draft = draft.copy(renderWhitespace = it) }
                EditorSettingToggle("高亮当前行", draft.highlightCurrentLine == true) { draft = draft.copy(highlightCurrentLine = it) }
                EditorSettingToggle("高亮括号匹配", draft.highlightBracketPairs == true) { draft = draft.copy(highlightBracketPairs = it) }
                EditorSettingToggle("光标动画", draft.cursorAnimation) { draft = draft.copy(cursorAnimation = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字号 ${draft.textSizeSp.toInt()}sp", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp - 1f).coerceAtLeast(6f)) }) { Text("−") }
                    TextButton(onClick = { draft = draft.copy(textSizeSp = (draft.textSizeSp + 1f).coerceAtMost(100f)) }) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tab Size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize - 1).coerceAtLeast(1)) }) { Text("−") }
                    Text("${draft.tabSize}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { draft = draft.copy(tabSize = (draft.tabSize + 1).coerceAtMost(32)) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft); onDismiss() }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorSettingToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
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
                        BottomTool.PROBLEMS -> DiagnosticsPanel(state)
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
