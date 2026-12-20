package com.zerostudio.idea.editor.language.psi.api

import java.util.Collections

/** Lightweight matching context replacing ProcessingContext and ElementPattern. */
class PsiReferenceContext(values: Map<String, Any?> = emptyMap()) {
  private val entries = Collections.unmodifiableMap(LinkedHashMap(values))
  operator fun get(key: String): Any? = entries[key]
  fun contains(key: String): Boolean = entries.containsKey(key)
  fun asMap(): Map<String, Any?> = entries
}

fun interface PsiElementPattern<T : PsiElement> {
  fun accepts(element: T, context: PsiReferenceContext): Boolean
}

/** Provider contributes references for one matched element. */
interface PsiReferenceProvider<T : PsiElement> {
  fun references(element: T, context: PsiReferenceContext): List<PsiReference>

  fun acceptsTarget(target: PsiElement): Boolean = true
}

/** Immutable registration descriptor; ordering is priority descending then stable ID. */
data class PsiReferenceProviderRegistration<T : PsiElement>(
  val id: String,
  val pattern: PsiElementPattern<T>,
  val provider: PsiReferenceProvider<T>,
  val priority: Double = DEFAULT_PRIORITY,
) {
  init {
    require(id.isNotBlank())
    require(priority.isFinite())
  }

  companion object {
    const val DEFAULT_PRIORITY: Double = 0.0
    const val HIGHER_PRIORITY: Double = 100.0
    const val LOWER_PRIORITY: Double = -100.0
  }
}

interface PsiReferenceRegistrar {
  fun <T : PsiElement> register(registration: PsiReferenceProviderRegistration<T>)
  fun unregister(id: String): Boolean

  /** Removes only the exact registration instance supplied by its owner. */
  fun unregister(registration: PsiReferenceProviderRegistration<out PsiElement>): Boolean {
    val current = registrations().firstOrNull { it.id == registration.id } ?: return false
    return current === registration && unregister(registration.id)
  }

  fun registrations(): List<PsiReferenceProviderRegistration<out PsiElement>>
}

/** Contributes providers through a language/project scoped registrar. */
fun interface PsiReferenceContributor {
  fun registerReferenceProviders(registrar: PsiReferenceRegistrar)
}

/** Queries all matching providers while isolating a provider's failure from other providers. */
interface PsiReferenceService {
  fun references(
    element: PsiElement,
    context: PsiReferenceContext = PsiReferenceContext(),
    targetHint: PsiElement? = null,
  ): List<PsiReference>
}
