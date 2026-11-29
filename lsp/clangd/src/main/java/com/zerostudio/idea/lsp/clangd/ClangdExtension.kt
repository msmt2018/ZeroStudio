package com.zerostudio.idea.lsp.clangd

import com.zerostudio.idea.lsp.api.ILanguageServerRegistry

object ClangdExtension {
  fun register(registry: ILanguageServerRegistry = ILanguageServerRegistry.getDefault()) {
    registry.register(ClangdLanguageServer())
  }
}
