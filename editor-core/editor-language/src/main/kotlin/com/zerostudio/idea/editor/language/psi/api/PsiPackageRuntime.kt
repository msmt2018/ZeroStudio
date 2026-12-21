package com.zerostudio.idea.editor.language.psi.api

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Language-specific package source; the platform owns ordering and registration lifecycle. */
interface PsiPackageProvider {
  val id: String
  val languageId: String

  suspend fun findPackage(qualifiedName: String): PsiPackage?

  suspend fun findPackages(directory: PsiDirectory): List<PsiPackage>

  /** Providers apply the supplied file scope while enumerating their package catalog. */
  fun allPackages(scope: PsiFileScope?): Sequence<PsiPackage>
}

/** Registration handle removes only the provider instance that created it. */
fun interface PsiPackageProviderRegistration : AutoCloseable {
  override fun close()
}

/**
 * Deterministic workspace package manager.
 *
 * Exactly one provider may own a provider ID. A language can contribute several providers;
 * lookup visits them by stable provider ID, while package enumeration de-duplicates package IDs
 * without materializing the provider's entire catalog.
 */
class DefaultPsiPackageManager : PsiPackageManager, AutoCloseable {
  private val lock = Any()
  private val providers = LinkedHashMap<String, PsiPackageProvider>()
  private val closed = AtomicBoolean(false)

  fun register(provider: PsiPackageProvider): PsiPackageProviderRegistration {
    require(provider.id.isNotBlank())
    require(provider.languageId.isNotBlank())
    synchronized(lock) {
      checkOpen()
      check(providers.putIfAbsent(provider.id, provider) == null) {
        "PSI package provider already registered: ${provider.id}"
      }
    }
    val active = AtomicBoolean(true)
    return PsiPackageProviderRegistration {
      if (active.compareAndSet(true, false)) {
        synchronized(lock) {
          if (providers[provider.id] === provider) providers.remove(provider.id)
        }
      }
    }
  }

  override suspend fun findPackage(languageId: String, qualifiedName: String): PsiPackage? {
    require(languageId.isNotBlank())
    require(qualifiedName.isNotBlank())
    val snapshot = providerSnapshot(languageId)
    for (provider in snapshot) {
      val result = provider.findPackage(qualifiedName) ?: continue
      require(result.id.languageId == languageId) {
        "Package provider ${provider.id} returned a package for another language"
      }
      require(result.qualifiedName == qualifiedName) {
        "Package provider ${provider.id} returned a different qualified package"
      }
      return result
    }
    return null
  }

  override suspend fun findPackages(
    languageId: String,
    directory: PsiDirectory,
  ): List<PsiPackage> {
    require(languageId.isNotBlank())
    val result = LinkedHashMap<PsiPackageId, PsiPackage>()
    providerSnapshot(languageId).forEach { provider ->
      provider.findPackages(directory).forEach { value ->
        require(value.id.languageId == languageId) {
          "Package provider ${provider.id} returned a package for another language"
        }
        result.putIfAbsent(value.id, value)
      }
    }
    return Collections.unmodifiableList(result.values.toList())
  }

  override suspend fun allPackages(
    languageId: String,
    scope: PsiFileScope?,
  ): Sequence<PsiPackage> {
    require(languageId.isNotBlank())
    val snapshot = providerSnapshot(languageId)
    return sequence {
      val emitted = HashSet<PsiPackageId>()
      for (provider in snapshot) {
        for (value in provider.allPackages(scope)) {
          check(!closed.get()) { "PSI package manager closed during enumeration" }
          require(value.id.languageId == languageId) {
            "Package provider ${provider.id} returned a package for another language"
          }
          if (emitted.add(value.id)) yield(value)
        }
      }
    }
  }

  override fun close() {
    synchronized(lock) {
      if (!closed.compareAndSet(false, true)) return
      providers.clear()
    }
  }

  private fun providerSnapshot(languageId: String): List<PsiPackageProvider> =
    synchronized(lock) {
      checkOpen()
      providers.values
        .filter { it.languageId == languageId }
        .sortedBy { it.id }
    }

  private fun checkOpen() {
    check(!closed.get()) { "PSI package manager is closed" }
  }
}
