package com.zerostudio.idea.lsp.clangd

import com.zerostudio.idea.lsp.api.AbstractServiceProvider
import com.zerostudio.idea.lsp.api.ICompletionProvider
import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.models.CompletionParams
import com.zerostudio.idea.lsp.models.CompletionResult
import java.nio.file.Path

class ClangdCompletionProvider : AbstractServiceProvider(), ICompletionProvider {
  override fun canComplete(file: Path): Boolean = file.extension.lowercase() in EXTENSIONS
  override fun complete(params: CompletionParams): CompletionResult {
    abortCompletionIfCancelled()
    val server = ILanguageServerRegistry.getDefault().getServer(ClangdLanguageServer.SERVER_ID) as? ClangdLanguageServer
    return server?.complete(params) ?: CompletionResult.EMPTY
  }
  private val Path.extension: String get() = fileName.toString().substringAfterLast('.', "")
  companion object { val EXTENSIONS = setOf("c", "cc", "cpp", "cxx", "h", "hh", "hpp", "hxx") }
}
