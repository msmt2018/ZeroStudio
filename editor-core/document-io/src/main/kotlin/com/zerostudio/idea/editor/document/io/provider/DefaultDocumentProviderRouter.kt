package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentProvider

class DefaultDocumentProviderRouter(private val registry: StorageProviderRegistry) {
  fun resolve(source: DocumentSource): DocumentProvider {
    val matches = registry.providers().filter { provider ->
      runCatching { provider.supports(source) }.getOrDefault(false)
    }
    return when (matches.size) {
      0 -> throw DocumentIoFailure.UnsupportedProvider(source.uri.toString())
      1 -> matches.single()
      else -> throw DocumentIoFailure.AmbiguousProvider(source.uri.toString(), matches.map { it.id })
    }
  }
}