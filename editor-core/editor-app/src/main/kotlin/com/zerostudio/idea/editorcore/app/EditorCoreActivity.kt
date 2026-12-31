package com.zerostudio.idea.editorcore.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.Debug
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.DocumentSaveOptions
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.encoding.BomEncodingDetectionProvider
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingDetectionService
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingRegistry
import com.zerostudio.idea.editor.api.encoding.StrictUtf8EncodingDetectionProvider
import com.zerostudio.idea.editor.api.features.SearchQuery
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.session.EditorConfiguration
import com.zerostudio.idea.editor.document.io.android.AndroidSafDocumentProvider
import com.zerostudio.idea.editor.document.io.android.AndroidUriDocumentSourceMapper
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.load.DocumentOpenCoordinator
import com.zerostudio.idea.editor.document.io.load.StreamingDocumentLoader
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter
import com.zerostudio.idea.editor.document.io.provider.FileDocumentProvider
import com.zerostudio.idea.editor.document.io.provider.StorageProviderRegistry
import com.zerostudio.idea.editor.document.io.save.DocumentSaveCoordinator
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import com.zerostudio.idea.editor.tools.search.PieceTreeSearchProvider
import com.zerostudio.idea.editorcore.app.actions.ActionRuntimePanel
import com.zerostudio.idea.editorcore.app.actions.EditorAppMenuBar
import com.zerostudio.idea.editorcore.app.actions.EditorAppMenuRuntime
import com.zerostudio.idea.editorcore.compose.ZeroCodeEditor
import com.zerostudio.idea.editorcore.compose.ZeroCodeEditorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.system.measureTimeMillis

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
internal enum class BottomTool { BUILD, GIT, LOGCAT, TERMINAL, PROBLEMS, ENGINE, ACTIONS }

private object EditorAppDocumentIoRuntime {
  // Open and save coordinators share metadata so a document opened by the foreground service
  // retains its encoding, BOM, line-ending and provider revision when the Activity saves it.
  val metadataStore = DocumentIoMetadataStore()
}

internal class EditorAppDocumentIoHost(context: Context) {
  private val appContext = context.applicationContext
  private val encodings = CompositeTextEncodingRegistry()
  private val metadataStore = EditorAppDocumentIoRuntime.metadataStore
  private val fileProvider = FileDocumentProvider()
  private val safProvider = AndroidSafDocumentProvider(
    resolver = appContext.contentResolver,
    stagingDirectory = appContext.cacheDir,
  )
  private val router = DefaultDocumentProviderRouter(
    StorageProviderRegistry(listOf(fileProvider, safProvider)),
  )
  private val detector = CompositeTextEncodingDetectionService(
    encodings,
    listOf(BomEncodingDetectionProvider(), StrictUtf8EncodingDetectionProvider()),
  )
  val saveCoordinator = DocumentSaveCoordinator(
    router = router,
    encodings = encodings,
    metadataStore = metadataStore,
  )
  private val loader = StreamingDocumentLoader(
    saveHandlerFactory = { initial -> saveCoordinator.saveHandler(initial) },
    metadataStore = metadataStore,
  )
  private val openCoordinator = DocumentOpenCoordinator(
    router = router,
    probe = EncodingProbe(detector),
    selectionPolicy = EncodingSelectionPolicy(encodings),
    loader = loader,
  )

  suspend fun openUri(
    uri: Uri,
    onProgress: ((com.zerostudio.idea.editor.document.io.load.DocumentLoadProgress) -> Unit)? = null,
  ): DocumentOpenResult {
    val source = AndroidUriDocumentSourceMapper.toDocumentSource(uri)
    return openCoordinator.open(
      source = source,
      options = DocumentOpenOptions(
        detectEncoding = true,
        preserveMixedLineEndings = true,
        readOnly = false,
      ),
      onProgress = onProgress,
    )
  }

  suspend fun saveDocument(document: EditorDocument, sourceUri: Uri?): SaveResult {
    val isFileScheme = sourceUri?.scheme.equals("file", ignoreCase = true)
    return if (sourceUri != null) {
      saveCoordinator.save(
        document,
        DocumentSaveOptions(atomicReplace = isFileScheme),
      )
    } else {
      document.save()
    }
  }
}

internal class IdeState : Closeable {
  val files = mutableStateListOf(
    IdeFile("sample:EditorCoreActivity.kt", "EditorCoreActivity.kt", "editor-core/editor-app/src/main/kotlin/.../EditorCoreActivity.kt", "K", EDITOR_SAMPLE),
    IdeFile("sample:build.gradle.kts", "build.gradle.kts", "editor-core/editor-app/build.gradle.kts", "G", GRADLE_SAMPLE),
    IdeFile("sample:AndroidManifest.xml", "AndroidManifest.xml", "editor-core/editor-app/src/main/AndroidManifest.xml", "X", MANIFEST_SAMPLE),
    IdeFile("sample:README.md", "README.md", "editor-core/editor-app/README.md", "T", README_SAMPLE),
  )

  private val documents = LinkedHashMap<String, EditorDocument>()
  private val editorStates = LinkedHashMap<String, ZeroCodeEditorState>()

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
  var statusMessage by mutableStateOf("原生 Piece Tree 编辑器已就绪")
  var commitMessage by mutableStateOf("")
  var engineRunning by mutableStateOf(false)
  var openFileRequest by mutableIntStateOf(0)
  var openFileConsumedRequest by mutableIntStateOf(0)
  var saveFileRequest by mutableIntStateOf(0)
  var saveFileConsumedRequest by mutableIntStateOf(0)
  var engineRunRequest by mutableIntStateOf(0)
  var engineConsumedRunRequest by mutableIntStateOf(0)
  val engineRunMutex = Mutex()
  var engineReport by mutableStateOf("尚未执行真实物理 16 MiB / 50 MiB / 100 MiB 测试。")
  val staged = mutableStateMapOf("EditorCoreActivity.kt" to false, "build.gradle.kts" to false)

  val current: IdeFile get() = files.firstOrNull { it.key == selectedKey } ?: files.first()

  fun attachOpenedDocument(uri: Uri, document: EditorDocument): IdeFile {
    val existing = files.firstOrNull { it.sourceUri == uri }
    val displayName = document.metadata.sourceName
      ?: uri.lastPathSegment?.substringAfterLast('/')
      ?: "untitled.txt"
    val badge = displayName.substringAfterLast('.', "F").take(1).uppercase()
    val key = existing?.key ?: "uri:${uri}:${UUID.randomUUID()}"

    if (existing != null) {
      editorStates.remove(existing.key)?.let { runCatching { it.close() } }
      documents.remove(existing.key)?.let { runCatching { it.close() } }
      files.remove(existing)
    }

    val entry = IdeFile(
      key = key,
      name = displayName,
      path = uri.toString(),
      badge = badge,
      sourceUri = uri,
    )
    files.add(entry)
    documents[key] = document
    editorStates[key] = ZeroCodeEditorState(
      document = document,
      initialConfiguration = EditorConfiguration(
        fontSizeSp = 14f,
        tabWidth = 4,
        showLineNumbers = true,
        wordWrap = false,
      ),
    )
    selectedKey = key
    return entry
  }

  fun editorStateFor(file: IdeFile): ZeroCodeEditorState = editorStates.getOrPut(file.key) {
    val document = documents.getOrPut(file.key) {
      PieceTreeEditorDocument(
        id = DocumentId("editor-app:${file.key}"),
        storage = PieceTreeDocumentBuffer.fromText(file.initialText),
        saveHandler = DocumentSaveHandler { snapshot ->
          var total = 0L
          var cursor = 0L
          while (cursor < snapshot.byteLength) {
            val chunk = snapshot.read(
              TextRange(TextOffset(cursor), TextOffset(snapshot.byteLength)),
              64 * 1024,
            )
            if (chunk.range.end.byteOffset <= cursor) break
            total += chunk.range.length
            cursor = chunk.range.end.byteOffset
          }
          statusMessage = "已保存 ${file.name}（v${snapshot.version.value}，${total} B）"
          SaveResult.Saved(snapshot.version)
        },
      )
    }
    ZeroCodeEditorState(
      document = document,
      initialConfiguration = EditorConfiguration(
        fontSizeSp = 14f,
        tabWidth = 4,
        showLineNumbers = true,
        wordWrap = false,
      ),
    )
  }

  val currentEditorState: ZeroCodeEditorState
    get() = editorStateFor(current)

  override fun close() {
    editorStates.values.forEach { runCatching { it.close() } }
    editorStates.clear()
    documents.values.forEach { runCatching { it.close() } }
    documents.clear()
  }
}

class EditorCoreActivity : ComponentActivity() {
  private lateinit var menuRuntime: EditorAppMenuRuntime
  private lateinit var ideState: IdeState
  private lateinit var documentIoHost: EditorAppDocumentIoHost
  private val documentServiceConnections = LinkedHashSet<ServiceConnection>()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    menuRuntime = EditorAppMenuRuntime("editor-app-${System.identityHashCode(this)}")
    ideState = IdeState()
    documentIoHost = EditorAppDocumentIoHost(this)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    setContent {
      MaterialTheme {
        Surface(
          Modifier.fillMaxSize().statusBarsPadding(),
          color = MaterialTheme.colorScheme.surface,
        ) {
          IdeEditorAdaptiveScreen(ideState, menuRuntime, documentIoHost)
        }
      }
    }
  }

  internal fun openDocumentInForeground(
    uri: Uri,
    onResult: (DocumentOpenResult) -> Unit,
  ) {
    val intent = Intent(this, EditorDocumentForegroundService::class.java)
    try {
      ContextCompat.startForegroundService(this, intent)
    } catch (failure: Throwable) {
      onResult(DocumentOpenResult.Failed(failure))
      return
    }

    lateinit var connection: ServiceConnection
    var bound = false
    fun releaseConnection() {
      if (!bound) return
      bound = false
      documentServiceConnections.remove(connection)
      runCatching { unbindService(connection) }
    }

    connection = object : ServiceConnection {
      override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        val service = (binder as? EditorDocumentForegroundService.LocalBinder)?.service()
        if (service == null) {
          releaseConnection()
          stopService(intent)
          onResult(DocumentOpenResult.Failed(IllegalStateException("Editor document service binder is unavailable")))
          return
        }
        val task = lifecycleScope.launch {
          try {
            val result = service.openDocument(uri).await()
            if (result is DocumentOpenResult.Opened) {
              service.claimDocument(result.document)
            }
            onResult(result)
          } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
          } catch (failure: Throwable) {
            onResult(DocumentOpenResult.Failed(failure))
          } finally {
            releaseConnection()
          }
        }
        task.invokeOnCompletion {
          if (isFinishing || isDestroyed) {
            runOnUiThread { releaseConnection() }
          }
        }
      }

      override fun onServiceDisconnected(name: ComponentName?) {
        releaseConnection()
      }

      override fun onBindingDied(name: ComponentName?) {
        releaseConnection()
        stopService(intent)
        onResult(DocumentOpenResult.Failed(IllegalStateException("Editor document service binding died")))
      }

      override fun onNullBinding(name: ComponentName?) {
        releaseConnection()
        stopService(intent)
        onResult(DocumentOpenResult.Failed(IllegalStateException("Editor document service returned a null binding")))
      }
    }

    documentServiceConnections.add(connection)
    bound = bindService(intent, connection, Context.BIND_AUTO_CREATE)
    if (!bound) {
      documentServiceConnections.remove(connection)
      stopService(intent)
      onResult(DocumentOpenResult.Failed(IllegalStateException("Unable to bind editor document service")))
    }
  }

  override fun onDestroy() {
    documentServiceConnections.toList().forEach { connection ->
      runCatching { unbindService(connection) }
    }
    documentServiceConnections.clear()
    try {
      if (::ideState.isInitialized) ideState.close()
      if (::menuRuntime.isInitialized) menuRuntime.close()
    } finally {
      super.onDestroy()
    }
  }
}

@Composable
private fun IdeEditorAdaptiveScreen(
  state: IdeState,
  menuRuntime: EditorAppMenuRuntime,
  ioHost: EditorAppDocumentIoHost,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  val openDocumentLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    state.statusMessage = "正在流式打开文件…"
    val activity = context as? EditorCoreActivity
    if (activity == null) {
      state.statusMessage = "打开失败：当前宿主不支持前台文档服务"
      return@rememberLauncherForActivityResult
    }
    activity.openDocumentInForeground(uri) { opened ->
      when (opened) {
        is DocumentOpenResult.Opened -> {
          val doc = opened.document
          val file = state.attachOpenedDocument(uri, doc)
          state.statusMessage =
            "已打开 ${file.name}（${doc.metadata.textEncoding.sourceEncoding.canonicalName} · ${doc.lineCount} 行 · ${doc.byteLength} B）"
        }
        is DocumentOpenResult.Rejected -> {
          state.statusMessage = "打开被拒绝：${opened.reason}"
        }
        is DocumentOpenResult.Failed -> {
          state.statusMessage = "打开失败：${opened.cause.javaClass.simpleName}: ${opened.cause.message}"
        }
      }
    }
  }

  LaunchedEffect(state) {
    snapshotFlow { state.openFileRequest }.collect { requested ->
      while (state.openFileConsumedRequest < requested) {
        state.openFileConsumedRequest += 1
        openDocumentLauncher.launch(arrayOf("text/*", "*/*"))
      }
    }
  }

  LaunchedEffect(state) {
    snapshotFlow { state.saveFileRequest }.collect { requested ->
      while (state.saveFileConsumedRequest < requested) {
        state.saveFileConsumedRequest += 1
        saveActiveDocument(state, ioHost)
      }
    }
  }

  LaunchedEffect(state) {
    snapshotFlow { state.engineRunRequest }.collect { requested ->
      while (state.engineConsumedRunRequest < requested) {
        state.engineConsumedRunRequest += 1
        runPieceTreeBenchmark(context, state)
      }
    }
  }

  BoxWithConstraints(Modifier.fillMaxSize()) {
    val expanded = maxWidth >= 840.dp
    Scaffold(
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      topBar = { TopChrome(state, expanded, menuRuntime, ioHost) },
      bottomBar = { BottomTools(state, menuRuntime) },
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
    AnimatedVisibility(
      !expanded && state.leftOpen,
      Modifier.fillMaxSize(),
      enter = slideInHorizontally { -it } + fadeIn(),
      exit = slideOutHorizontally { -it } + fadeOut(),
    ) {
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        LeftDrawer(state, true, { state.leftOpen = false }, Modifier.fillMaxSize())
      }
    }
    AnimatedVisibility(
      !expanded && state.rightOpen,
      Modifier.fillMaxSize(),
      enter = slideInHorizontally { it } + fadeIn(),
      exit = slideOutHorizontally { it } + fadeOut(),
    ) {
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        RightDrawer(state, true, { state.rightOpen = false }, Modifier.fillMaxSize())
      }
    }
  }
}

private suspend fun saveActiveDocument(state: IdeState, ioHost: EditorAppDocumentIoHost) {
  val file = state.current
  val editor = state.currentEditorState
  state.statusMessage = "正在保存 ${file.name}…"
  when (val result = ioHost.saveDocument(editor.document, file.sourceUri)) {
    is SaveResult.Saved -> {
      state.statusMessage = "已保存 ${file.name}（v${result.version.value}）"
    }
    is SaveResult.Conflict -> {
      state.statusMessage = "保存冲突（v${result.currentVersion.value}）：源文件已被外部修改"
    }
    is SaveResult.Failed -> {
      state.statusMessage = "保存失败：${result.cause.javaClass.simpleName}: ${result.cause.message}"
    }
  }
}

@Composable
private fun TopChrome(
  state: IdeState,
  expanded: Boolean,
  menuRuntime: EditorAppMenuRuntime,
  ioHost: EditorAppDocumentIoHost,
) {
  val scope = rememberCoroutineScope()
  val activeEditor = state.currentEditorState
  val sessionState by activeEditor.session.stateFlow.collectAsState()

  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
    Column {
      Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
          .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        ToolButton("☰", "左侧工具窗") { if (expanded) state.leftExpanded = !state.leftExpanded else state.leftOpen = true }
        Box(Modifier.weight(1f)) {
          EditorAppMenuBar(state = state, expanded = expanded, menuRuntime = menuRuntime)
        }
        ToolButton("☰", "右侧工具窗") { if (expanded) state.rightExpanded = !state.rightExpanded else state.rightOpen = true }
      }
      HorizontalDivider()
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          ToolButton("📂", "打开文件") { state.openFileRequest = Math.incrementExact(state.openFileRequest) }
          ToolButton("↶", "撤销") {
            scope.launch {
              activeEditor.undo()
              state.statusMessage = "撤销 → v${activeEditor.document.version.value}"
            }
          }
          ToolButton("↷", "重做") {
            scope.launch {
              activeEditor.redo()
              state.statusMessage = "重做 → v${activeEditor.document.version.value}"
            }
          }
          ToolButton("▣", "保存") {
            scope.launch { saveActiveDocument(state, ioHost) }
          }
          ToolButton("≡", "自动换行切换") {
            val cfg = sessionState.configuration
            activeEditor.updateConfiguration(cfg.copy(wordWrap = !cfg.wordWrap))
            state.statusMessage = if (!cfg.wordWrap) "已开启自动换行" else "已关闭自动换行"
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Surface(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))
              .clickable {
                state.engineRunRequest = Math.incrementExact(state.engineRunRequest)
                state.bottomTool = BottomTool.ENGINE
                state.bottomExpanded = true
              },
            color = MaterialTheme.colorScheme.primaryContainer,
          ) {
            Box(contentAlignment = Alignment.Center) { Text("▶", color = MaterialTheme.colorScheme.onPrimaryContainer) }
          }
          ToolButton("⌕", "全局搜索") {
            state.searchVisible = !state.searchVisible
            if (!state.searchVisible) {
              activeEditor.clearSearch()
              state.searchStatus = ""
            }
          }
        }
      }
      AnimatedVisibility(state.searchVisible) {
        Row(
          Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("⌕", Modifier.padding(end = 8.dp))
          BasicTextField(
            value = state.search,
            onValueChange = { query ->
              state.search = query
              scope.launch {
                if (query.isEmpty()) {
                  activeEditor.clearSearch()
                  state.searchStatus = ""
                } else {
                  val hits = activeEditor.search(SearchQuery(query))
                  state.searchStatus = if (hits.isEmpty()) "0/0" else "1/${hits.size}"
                }
              }
            },
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
          )
          if (state.searchStatus.isNotEmpty()) {
            Text(state.searchStatus, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp))
          }
          ToolButton("↓", "下一个") {
            scope.launch {
              activeEditor.jumpToNextSearchMatch()
              val total = activeEditor.searchMatches.size
              state.searchStatus = if (total == 0) "0/0" else "${activeEditor.currentSearchIndex + 1}/$total"
            }
          }
          ToolButton("×", "关闭搜索") {
            state.searchVisible = false
            activeEditor.clearSearch()
            state.searchStatus = ""
          }
        }
      }
      Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState())) {
        state.files.forEach { file ->
          val selected = file.key == state.selectedKey
          val dirty = state.editorStateFor(file).document.isDirty
          Column(
            Modifier.widthIn(min = 112.dp)
              .background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
              .clickable { state.selectedKey = file.key },
          ) {
            Row(
              Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(file.badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
              Text(if (dirty) "${file.name} *" else file.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
  val scope = rememberCoroutineScope()
  val editorState = state.currentEditorState
  val sessionState by editorState.session.stateFlow.collectAsState()
  val dirty = editorState.document.isDirty

  Column(modifier.background(MaterialTheme.colorScheme.surface)) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(state.current.path, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(
          "v${sessionState.documentVersion.value} · ${editorState.document.lineCount}L · ${editorState.document.byteLength}B" +
            (if (dirty) " · 未保存" else ""),
          Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
          style = MaterialTheme.typography.labelSmall,
        )
      }
    }

    ZeroCodeEditor(
      state = editorState,
      modifier = Modifier.weight(1f).fillMaxWidth(),
    )

    Row(
      Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 10.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(state.statusMessage, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(
        "offset ${sessionState.cursor.primary.caret.byteOffset}",
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (!expanded) {
      Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
        val symbols = listOf("{", "}", "(", ")", "[", "]", "=", ".", ",", ":", ";", "\"", "'", "/", "//", "+", "-", "*", "|", "->")
        Column(Modifier.fillMaxWidth().padding(4.dp)) {
          symbols.chunked(10).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
              row.forEach { symbol ->
                Box(
                  Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { scope.launch { editorState.insertText(symbol) } },
                  contentAlignment = Alignment.Center,
                ) {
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
        Text("原生 Compose 编辑器 · Piece Tree", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      ToolButton("📂", "打开文件") {
        if (fullscreen) close()
        state.openFileRequest = Math.incrementExact(state.openFileRequest)
      }
      if (!fullscreen) ToolButton("−", "收起", close)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
      LeftTool.entries.forEach { tool ->
        FilterChip(
          state.leftTool == tool,
          { state.leftTool = tool },
          label = { Text(when (tool) { LeftTool.PROJECT -> "文件树"; LeftTool.COMMIT -> "Git 提交"; LeftTool.BRANCHES -> "分支/历史" }) },
        )
      }
    }
    HorizontalDivider()
    when (state.leftTool) {
      LeftTool.PROJECT -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(10.dp)) {
        Text("工作区文件", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        state.files.forEach { file ->
          Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
              .background(if (file.key == state.selectedKey) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
              .clickable { state.selectedKey = file.key; if (fullscreen) close() }
              .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(file.badge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(file.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }
      LeftTool.COMMIT -> Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("工作区变更", style = MaterialTheme.typography.titleSmall)
        Text("Git 后端尚未连接。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(state.commitMessage, { state.commitMessage = it }, modifier = Modifier.fillMaxWidth(), label = { Text("提交说明") }, minLines = 2)
        Button({}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Commit & Push（未连接 Git）") }
      }
      LeftTool.BRANCHES -> Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("分支与历史", style = MaterialTheme.typography.titleSmall)
        Text("Git 仓库未连接。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
      RightTool.entries.forEach { tool ->
        FilterChip(
          state.rightTool == tool,
          { state.rightTool = tool },
          label = { Text(when (tool) { RightTool.AI -> "AI 助手"; RightTool.PULL_REQUESTS -> "云端 PR"; RightTool.PIPELINES -> "CI/CD" }) },
        )
      }
    }
    HorizontalDivider()
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      when (state.rightTool) {
        RightTool.AI -> Card {
          Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI 编程助手", style = MaterialTheme.typography.titleMedium)
            Text("当前文件：" + state.current.name, style = MaterialTheme.typography.labelMedium)
          }
        }
        RightTool.PULL_REQUESTS -> Card {
          Column(Modifier.padding(14.dp)) { Text("GitHub / Gitee / GitLab 账号尚未连接。") }
        }
        RightTool.PIPELINES -> Card {
          Column(Modifier.padding(14.dp)) { Text("尚未连接代码托管平台。") }
        }
      }
    }
  }
}

@Composable
private fun BottomTools(state: IdeState, menuRuntime: EditorAppMenuRuntime) {
  Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp) {
    Column {
      AnimatedVisibility(state.bottomExpanded) {
        Column {
          Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
              .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(state.bottomTool.name + " · ZeroStudio Editor Core", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            ToolButton("−", "收起") { state.bottomExpanded = false }
          }
          when (state.bottomTool) {
            BottomTool.BUILD -> Console(listOf("Build 工具窗已就绪。"))
            BottomTool.GIT -> Console(listOf("Git 后端未连接。"))
            BottomTool.LOGCAT -> Console(listOf("Logcat 数据源未连接。"))
            BottomTool.TERMINAL -> Console(listOf("Terminal 后端未连接。"))
            BottomTool.PROBLEMS -> Console(listOf("问题检查器尚未接入诊断数据源。"))
            BottomTool.ENGINE -> EnginePanel(state)
            BottomTool.ACTIONS -> ActionRuntimePanel(menuRuntime)
          }
        }
      }
      Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          BottomTool.entries.forEach { tool ->
            FilterChip(
              state.bottomTool == tool && state.bottomExpanded,
              { state.bottomTool = tool; state.bottomExpanded = true },
              label = {
                Text(
                  when (tool) {
                    BottomTool.BUILD -> "Build"; BottomTool.GIT -> "Git"; BottomTool.LOGCAT -> "Logcat"
                    BottomTool.TERMINAL -> "Terminal"; BottomTool.PROBLEMS -> "Problems"
                    BottomTool.ENGINE -> "Engine"; BottomTool.ACTIONS -> "Actions"
                  },
                  style = MaterialTheme.typography.labelSmall,
                )
              },
            )
          }
        }
        ToolButton(if (state.bottomExpanded) "⌄" else "⌃", "展开或收起") { state.bottomExpanded = !state.bottomExpanded }
      }
    }
  }
}

@Composable
private fun Console(lines: List<String>) {
  Column(
    Modifier.fillMaxWidth().heightIn(min = 76.dp, max = 132.dp)
      .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    lines.forEach {
      Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun EnginePanel(state: IdeState) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  Column(
    Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(7.dp),
  ) {
    Text("Piece Tree 真实物理大文件测试（16 MiB → 50 MiB → 100 MiB）", style = MaterialTheme.typography.titleSmall)
    Text("在 cacheDir 真实生成物理文件，执行流式打开、有界窗口读取、编辑/撤销、跨页搜索与流式写盘校验。", style = MaterialTheme.typography.bodySmall)
    Button(
      enabled = !state.engineRunning,
      onClick = { scope.launch { runPieceTreeBenchmark(context, state) } },
    ) { Text(if (state.engineRunning) "正在运行物理大文件测试…" else "运行 16 / 50 / 100 MiB 物理压测") }
    Text(state.engineReport, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
  }
}

private suspend fun runPieceTreeBenchmark(context: Context, state: IdeState) {
  state.engineRunMutex.withLock {
    state.engineRunning = true
    val tiersMb = listOf(16, 50, 100)
    val reportLines = ArrayList<String>(tiersMb.size + 1)
    state.engineReport = "准备执行真实物理大文件压测（16 MiB → 50 MiB → 100 MiB）…"

    try {
      val cacheDir = context.applicationContext.cacheDir
      val fileProvider = FileDocumentProvider()

      for (sizeMb in tiersMb) {
        val targetBytes = sizeMb.toLong() * 1024L * 1024L
        if (cacheDir.usableSpace < targetBytes * 2L + 16L * 1024L * 1024L) {
          reportLines += "[$sizeMb MiB] 跳过：剩余磁盘空间不足（可用 ${cacheDir.usableSpace / (1024L * 1024L)} MiB）"
          state.engineReport = reportLines.joinToString("\n\n")
          continue
        }

        state.engineReport = (reportLines + "[$sizeMb MiB] 正在写入物理测试文件并执行流式测试…")
          .joinToString("\n\n")

        val sourceFile = File(cacheDir, "piecetree-bench-$sizeMb-${UUID.randomUUID()}.txt")
        val savedFile = File(cacheDir, "piecetree-bench-$sizeMb-${UUID.randomUUID()}.out")

        val tierSummary = withContext(Dispatchers.IO) {
          try {
            // 1. 流式写入真实物理文件（零整文件内存缓冲）
            val writeBlock = ByteArray(64 * 1024)
            val patternLine = "0123456789abcdef-ZeroStudio-PieceTree-128B-benchmark-line-padding-payload-abcdefgh0123456789abcdef-line-end-marker\n".toByteArray(Charsets.UTF_8)
            val writeMs = measureTimeMillis {
              BufferedOutputStream(FileOutputStream(sourceFile), 256 * 1024).use { out ->
                var written = 0L
                val firstTag = "bench-header-$sizeMb\n".toByteArray(Charsets.UTF_8)
                out.write(firstTag)
                written += firstTag.size
                var fillPos = 0
                while (fillPos + patternLine.size <= writeBlock.size) {
                  System.arraycopy(patternLine, 0, writeBlock, fillPos, patternLine.size)
                  fillPos += patternLine.size
                }
                while (written < targetBytes) {
                  val remain = targetBytes - written
                  if (remain >= fillPos) {
                    out.write(writeBlock, 0, fillPos)
                    written += fillPos
                  } else {
                    out.write(writeBlock, 0, remain.toInt())
                    written += remain
                  }
                }
                out.flush()
              }
            }

            // 2. 通过 FileDocumentProvider + PieceTreeDocumentBuffer.open 流式打开
            val source = DocumentSource(sourceFile.toURI())
            val inputHandle = fileProvider.openInput(source)
            val buffer: PieceTreeDocumentBuffer
            val openMs = measureTimeMillis {
              buffer = inputHandle.use { handle ->
                PieceTreeDocumentBuffer.open(handle.stream, Charsets.UTF_8)
              }
            }

            val document = PieceTreeEditorDocument(
              id = DocumentId("bench-$sizeMb"),
              storage = buffer,
              saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
            )
            try {
              val stats = buffer.statistics()

              // 3. 有界窗口读取 + 编辑/撤销 + 跨页搜索
              var midWindowLen = 0
              var searchFound = false
              val opsMs = measureTimeMillis {
                val midStart = (document.byteLength / 2L).coerceAtLeast(0L)
                val midWin = document.readWindow(
                  TextRange(TextOffset(midStart), TextOffset(minOf(document.byteLength, midStart + 4096L))),
                )
                midWindowLen = midWin.text.length

                val v0 = document.version
                document.apply(
                  EditTransaction(
                    expectedVersion = v0,
                    edits = listOf(TextEdit(TextRange(TextOffset(0L), TextOffset(0L)), "// header\n")),
                    origin = EditOrigin.USER,
                  ),
                )
                document.undo()

                val hit = PieceTreeSearchProvider(document)
                  .findNext(SearchQuery("bench-header-$sizeMb"), TextOffset(0L))
                searchFound = hit != null
              }

              // 4. 流式写回第二个物理文件并校验字节数完全一致
              val saveMs = measureTimeMillis {
                FileOutputStream(savedFile).use { out ->
                  document.writeTo(out, Charsets.UTF_8, includeBom = false)
                }
              }
              val byteExact = savedFile.length() == sourceFile.length()
              val javaHeapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L)
              val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)

              "[$sizeMb MiB | 物理字节 ${sourceFile.length()}]\n" +
                "写源: ${writeMs}ms | 流式打开: ${openMs}ms | 读写/编辑/撤销/搜索: ${opsMs}ms | 流式保存: ${saveMs}ms\n" +
                "行数: ${stats.lineCount} | Piece: ${stats.pieceCount} | 窗口: ${midWindowLen}B | 搜索命中: $searchFound | 写盘一致: $byteExact\n" +
                "JavaHeap: ${javaHeapMb} MiB | NativeHeap: ${nativeHeapMb} MiB"
            } finally {
              document.close()
            }
          } finally {
            runCatching { sourceFile.delete() }
            runCatching { savedFile.delete() }
          }
        }

        reportLines += tierSummary
        state.engineReport = reportLines.joinToString("\n\n")
      }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      reportLines += "测试失败：${failure.javaClass.simpleName}: ${failure.message}"
      state.engineReport = reportLines.joinToString("\n\n")
    } finally {
      state.engineRunning = false
    }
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
// ZeroStudio Native Compose Editor
// Backed by PieceTreeEditorDocument + DefaultEditorSession + ZeroCodeEditor

class EditorCoreSample {
    fun greet(name: String): String {
        val message = "Hello, ${'$'}name!"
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

Native Compose editor backed by Piece Tree storage:
- Real SAF/file streaming open & save
- 16 / 50 / 100 MiB physical storage benchmarks
- Streaming search, multi-cursor & undo/redo
""".trimIndent()