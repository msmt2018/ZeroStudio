package com.zerostudio.idea.editorcore.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.editor.api.widget.EditorWidgetConfiguration
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editorcore.compose.SoraCodeEditor
import com.zerostudio.idea.editorcore.compose.rememberSoraCodeEditorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.measureTimeMillis

class EditorCoreActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          EditorCoreLabScreen()
        }
      }
    }
  }
}

private enum class EditorLabPage(val title: String) {
  INTERACTIVE_EDITOR("交互编辑"),
  LARGE_DOCUMENT("大文本引擎"),
}

@Composable
private fun EditorCoreLabScreen() {
  var selectedPage by remember { mutableStateOf(EditorLabPage.INTERACTIVE_EDITOR) }

  Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
    Text(
      text = "ZeroStudio Editor Core",
      style = MaterialTheme.typography.headlineSmall,
    )
    Text(
      text = "独立编辑器核心集成与设备验证宿主",
      style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(modifier = Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      EditorLabPage.entries.forEach { page ->
        if (selectedPage == page) {
          Button(onClick = { selectedPage = page }) {
            Text(page.title)
          }
        } else {
          OutlinedButton(onClick = { selectedPage = page }) {
            Text(page.title)
          }
        }
      }
    }
    Spacer(modifier = Modifier.height(12.dp))
    when (selectedPage) {
      EditorLabPage.INTERACTIVE_EDITOR -> InteractiveEditorPage(
        modifier = Modifier.weight(1f).fillMaxWidth(),
      )
      EditorLabPage.LARGE_DOCUMENT -> LargeDocumentPage(
        modifier = Modifier.weight(1f).fillMaxWidth(),
      )
    }
  }
}

@Composable
private fun InteractiveEditorPage(modifier: Modifier = Modifier) {
  val editorState = rememberSoraCodeEditorState()
  var showLineNumbers by remember { mutableStateOf(true) }
  var wordWrap by remember { mutableStateOf(false) }
  val configuration = remember(showLineNumbers, wordWrap) {
    EditorWidgetConfiguration(
      editable = true,
      wordWrap = wordWrap,
      lineNumbers = showLineNumbers,
      pinLineNumbers = true,
      highlightCurrentLine = true,
      highlightBracketPair = true,
      tabWidth = 4,
      textSizeSp = 14f,
    )
  }

  Column(modifier = modifier) {
    Text(
      text = "Sora 兼容控件交互验证",
      style = MaterialTheme.typography.titleMedium,
    )
    Text(
      text = "验证输入、光标、选择、撤销/重做、语言挂载入口和控件配置。",
      style = MaterialTheme.typography.bodySmall,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      OutlinedButton(onClick = { editorState.undo() }) { Text("撤销") }
      OutlinedButton(onClick = { editorState.redo() }) { Text("重做") }
      OutlinedButton(onClick = { editorState.selectAll() }) { Text("全选") }
      OutlinedButton(onClick = { editorState.insertText("\n// Editor Core input test\n") }) {
        Text("插入")
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      OutlinedButton(onClick = { showLineNumbers = !showLineNumbers }) {
        Text(if (showLineNumbers) "隐藏行号" else "显示行号")
      }
      OutlinedButton(onClick = { wordWrap = !wordWrap }) {
        Text(if (wordWrap) "关闭自动换行" else "开启自动换行")
      }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Card(modifier = Modifier.weight(1f).fillMaxWidth()) {
      SoraCodeEditor(
        modifier = Modifier.fillMaxSize(),
        state = editorState,
        configuration = configuration,
        initialText = EDITOR_SAMPLE,
      )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = "边界说明：当前 Sora AndroidView host 用于常规交互兼容性测试；大文本验证走 Piece Tree 有界窗口路径，不会把完整大文件传入 Sora。",
      style = MaterialTheme.typography.bodySmall,
    )
  }
}

@Composable
private fun LargeDocumentPage(modifier: Modifier = Modifier) {
  val scope = rememberCoroutineScope()
  var running by remember { mutableStateOf(false) }
  var report by remember {
    mutableStateOf("尚未执行。点击下方按钮将通过 PieceTreeDocumentBuffer 分块构建约 16 MiB 文本，并只读取中间的 4 KiB 窗口。")
  }

  Column(
    modifier = modifier.verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Piece Tree 大文本处理验证", style = MaterialTheme.typography.titleMedium)
    Text(
      "使用固定大小文本块构建文档，检查逻辑长度、Piece 数量、保留文本量，并执行有界窗口读取。整个流程不创建完整文档 String。",
      style = MaterialTheme.typography.bodyMedium,
    )
    Button(
      enabled = !running,
      onClick = {
        scope.launch {
          running = true
          report = "正在构建和读取文档…"
          try {
            report = withContext(Dispatchers.Default) {
              var output = ""
              val elapsed = measureTimeMillis {
                val builder = PieceTreeDocumentBuffer.Companion.Builder()
                val chunk = "0123456789abcdef\n".repeat(3_855)
                repeat(256) {
                  builder.appendChunk(chunk)
                }
                val document = builder.build()
                try {
                  val statistics = document.statistics()
                  val window = document.readWindow(
                    (document.lengthUtf16 / 2L),
                    4 * 1024,
                  )
                  output = buildString {
                    appendLine("构建耗时：")
                    appendLine("逻辑 UTF-16 单元：${statistics.logicalUtf16Units}")
                    appendLine("保留 UTF-16 单元：${statistics.retainedUtf16Units}")
                    appendLine("行数：${statistics.lineCount}")
                    appendLine("Piece 数量：${statistics.pieceCount}")
                    appendLine("文档版本：${statistics.version}")
                    appendLine("窗口起始 UTF-16 偏移：${window.startUtf16Offset}")
                    appendLine("窗口长度：${window.text.length}")
                    appendLine("窗口预览：${window.text.take(96)}")
                  }
                } finally {
                  document.close()
                }
              }
              "总耗时：${elapsed} ms\n$output"
            }
          } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            report = "测试失败：${failure::class.java.simpleName}: ${failure.message}"
          } finally {
            running = false
          }
        }
      },
    ) {
      Text(if (running) "测试运行中…" else "运行 16 MiB Piece Tree 测试")
    }
    Card(modifier = Modifier.fillMaxWidth()) {
      Text(
        text = report,
        modifier = Modifier.padding(12.dp),
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

private val EDITOR_SAMPLE = """
// ZeroStudio Editor Core interactive test
// This screen is an independent application and does not depend on core:app.

class EditorCoreSample {
    fun editAndInspect(): String {
        val message = "Compose host + Sora compatibility"
        return message
    }
}
""".trimIndent()
