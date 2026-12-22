package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Language-keyed factory registry. Highest priority wins; ties preserve registration order.
 * A factory is resolved by stable language ID, not Language object identity.
 */
object LanguageFileViewProviders {
  private data class Entry(
    val factory: FileViewProviderFactory,
    val priority: Int,
    val order: Long,
  )
  private val sequence = AtomicLong()
  private val factories = ConcurrentHashMap<String, CopyOnWriteArrayList<Entry>>()

  @JvmStatic fun register(
    language: PsiLanguage,
    factory: FileViewProviderFactory,
    priority: Int = 0,
  ): AutoCloseable {
    val list = factories.computeIfAbsent(language.id) { CopyOnWriteArrayList() }
    val entry = Entry(factory, priority, sequence.getAndIncrement())
    list.add(entry)
    return AutoCloseable {
      list.remove(entry)
      if (list.isEmpty()) factories.remove(language.id, list)
    }
  }

  @JvmStatic fun getFactory(language: PsiLanguage): FileViewProviderFactory? =
    factories[language.id]?.minWithOrNull(
      compareByDescending<Entry> { it.priority }.thenBy { it.order },
    )?.factory

  @JvmStatic fun create(
    file: PsiVirtualFile,
    language: PsiLanguage,
    manager: PsiManager,
    eventSystemEnabled: Boolean,
  ): FileViewProvider {
    val factory = getFactory(language)
      ?: throw IllegalStateException("No FileViewProviderFactory registered for language ${language.id}")
    val provider = factory.createFileViewProvider(file, language, manager, eventSystemEnabled)
    require(provider.virtualFile.stableId == file.stableId && provider.virtualFile.uri == file.uri) {
      "Factory returned a provider for a different VFS identity"
    }
    require(provider.manager.project.stableId == manager.project.stableId) {
      "Factory returned a provider owned by a different project"
    }
    require(provider.baseLanguage.isSameLanguage(language)) {
      "Factory returned base language ${provider.baseLanguage.id}, expected ${language.id}"
    }
    return provider
  }

  @JvmStatic fun clear() { factories.clear() }
}
