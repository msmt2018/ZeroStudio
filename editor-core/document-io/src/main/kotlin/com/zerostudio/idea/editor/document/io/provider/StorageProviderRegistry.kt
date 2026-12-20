package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.document.io.api.DocumentProvider
import java.util.concurrent.atomic.AtomicReference

class StorageProviderRegistry(providers: Collection<DocumentProvider> = emptyList()) {
  private val current = AtomicReference<List<DocumentProvider>>(validated(providers))

  fun providers(): List<DocumentProvider> = current.get()

  @Synchronized
  fun register(provider: DocumentProvider) {
    val before = current.get()
    require(before.none { it.id == provider.id }) { "Duplicate document provider id: ${provider.id}" }
    current.set(validated(before + provider))
  }

  @Synchronized
  fun unregister(providerId: String): Boolean {
    val before = current.get()
    val after = before.filterNot { it.id == providerId }
    if (after.size == before.size) return false
    current.set(after)
    return true
  }

  private fun validated(values: Collection<DocumentProvider>): List<DocumentProvider> {
    require(values.all { it.id.isNotBlank() })
    require(values.map { it.id }.distinct().size == values.size) { "Provider IDs must be unique" }
    return values.toList()
  }
}