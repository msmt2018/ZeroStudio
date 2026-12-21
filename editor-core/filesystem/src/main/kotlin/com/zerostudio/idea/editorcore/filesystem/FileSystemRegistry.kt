package com.zerostudio.idea.editorcore.filesystem

import java.util.concurrent.ConcurrentHashMap

/** Thread-safe provider registry keyed by URI scheme. */
class FileSystemRegistry(providers: Iterable<FileSystemProvider> = emptyList()) {
  private val providersByScheme = ConcurrentHashMap<String, FileSystemProvider>()

  init {
    providers.forEach(::register)
  }

  fun register(provider: FileSystemProvider) {
    val normalizedScheme = provider.scheme.lowercase()
    require(normalizedScheme.isNotBlank()) { "Provider scheme must not be blank" }
    check(providersByScheme.putIfAbsent(normalizedScheme, provider) == null) {
      "A filesystem provider is already registered for scheme '$normalizedScheme'"
    }
  }

  fun replace(provider: FileSystemProvider): FileSystemProvider? =
    providersByScheme.put(provider.scheme.lowercase(), provider)

  fun unregister(scheme: String): FileSystemProvider? =
    providersByScheme.remove(scheme.lowercase())

  fun providerFor(resource: FileResource): FileSystemProvider =
    providersByScheme[resource.scheme]
      ?: throw FileSystemException("No filesystem provider registered for scheme '${resource.scheme}'")

  fun registeredSchemes(): Set<String> = providersByScheme.keys.toSet()
}
