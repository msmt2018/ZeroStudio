package com.zerostudio.idea.lsp.java.actions.common

import com.google.googlejavaformat.java.FormatterException
import com.google.googlejavaformat.java.ImportOrderer
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.hasRequiredData
import com.zerostudio.idea.actions.markInvisible
import com.zerostudio.idea.actions.requireEditor
import com.zerostudio.idea.editor.api.IEditor
import com.zerostudio.idea.lsp.java.JavaLanguageServer
import com.zerostudio.idea.lsp.java.actions.BaseJavaCodeAction
import com.zerostudio.idea.lsp.java.models.JavaServerSettings
import com.zerostudio.idea.resources.R.string
import io.github.rosemoe.sora.widget.CodeEditor
import org.slf4j.LoggerFactory

class OrganizeImportsAction : BaseJavaCodeAction() {

  override val id: String = "lsp_java_organizeImports"
  override var label: String = ""
  override val titleTextRes: Int = string.action_organize_imports

  companion object {

    private val log = LoggerFactory.getLogger(OrganizeImportsAction::class.java)
  }

  override fun prepare(data: ActionData) {
    super.prepare(data)
    if (!visible) {
      return
    }

    if (!data.hasRequiredData(CodeEditor::class.java)) {
      markInvisible()
      return
    }

    visible = true
    enabled = true
  }

  override suspend fun execAction(data: ActionData): Any {
    val watch = com.zerostudio.idea.utils.StopWatch("Organize imports")
    return try {
      val editor = data.requireEditor()
      val content = editor.text
      val server = data[JavaLanguageServer::class.java]
      val settings = server!!.settings as JavaServerSettings
      val output = ImportOrderer.reorderImports(content.toString(), settings.style)
      watch.log()
      output
    } catch (e: FormatterException) {
      log.error("Failed to reorder imports", e)
      false
    }
  }

  override fun postExec(data: ActionData, result: Any) {
    super.postExec(data, result)
    if (result is String) {
      if (result.isNotEmpty()) {
        val editor = data.requireEditor()
        val cursor = editor.cursor.left()

        editor.text.apply {
          val endLine = getLine(lineCount - 1)
          replace(0, 0, lineCount - 1, endLine.length + endLine.lineSeparator.length, result)
        }

        (editor as? IEditor?)?.also {
          it.setSelectionAround(cursor)
          editor.ensureSelectionVisible()
        }
      }
    }
  }
}
