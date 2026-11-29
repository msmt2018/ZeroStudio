package com.zerostudio.idea.lsp.clangd

import java.io.File

object ClangdSysrootResolver {
  fun resolve(projectDir: File, settings: ClangdServerSettings = ClangdServerSettings()): NdkToolchainLocator.Toolchain =
      NdkToolchainLocator.resolve(projectDir, settings)
}
