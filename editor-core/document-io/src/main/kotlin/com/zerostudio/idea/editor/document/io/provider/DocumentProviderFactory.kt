package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.document.io.api.DocumentProvider

object DocumentProviderFactory {
  fun create(providers: Collection<DocumentProvider> = listOf(FileDocumentProvider())): DefaultDocumentProviderRouter =
    DefaultDocumentProviderRouter(StorageProviderRegistry(providers))
}