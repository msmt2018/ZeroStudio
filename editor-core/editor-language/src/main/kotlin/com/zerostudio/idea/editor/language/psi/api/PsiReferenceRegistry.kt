package com.zerostudio.idea.editor.language.psi.api

import kotlinx.coroutines.CancellationException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Thread-safe provider registry with deterministic priority and identifier ordering. */
class DefaultPsiReferenceRegistrar : PsiReferenceRegistrar, AutoCloseable {
  private val lock = Any()
  private val entries = ConcurrentHashMap<String, PsiReferenceProviderRegistration<out PsiElement>>()
  private val closed = AtomicBoolean(false)

  override fun <T : PsiElement> register(registration: PsiReferenceProviderRegistration<T>) {
    synchronized(lock) {
      check(!closed.get()) { "PSI reference registrar is closed" }
      check(entries.putIfAbsent(registration.id, registration) == null) {
        "PSI reference provider already registered: ${registration.id}"
      }
    }
  }

  override fun unregister(registration: PsiReferenceProviderRegistration<out PsiElement>): Boolean =
    synchronized(lock) {
      if (closed.get()) return@synchronized false
      val current = entries[registration.id]
      if (current === registration) {
        entries.remove(registration.id, current)
        true
      } else {
        false
      }
    }

  override fun unregister(id: String): Boolean {
    require(id.isNotBlank())
    return synchronized(lock) {
      if (closed.get()) false else entries.remove(id) != null
    }
  }

  override fun registrations(): List<PsiReferenceProviderRegistration<out PsiElement>> =
    synchronized(lock) {
      if (closed.get()) return@synchronized emptyList()
      Collections.unmodifiableList(
        entries.values.sortedWith(
          compareByDescending<PsiReferenceProviderRegistration<out PsiElement>> { it.priority }
            .thenBy { it.id },
        ),
      )
    }

  override fun close() {
    synchronized(lock) {
      if (!closed.compareAndSet(false, true)) return
      entries.clear()
    }
  }
}

/**
 * Default provider service. A provider failure is isolated so one extension cannot suppress
 * references contributed by unrelated providers. Failures can be observed through [onFailure].
 */
class DefaultPsiReferenceService(
  private val registrar: PsiReferenceRegistrar,
  private val onFailure: (providerId: String, error: Throwable) -> Unit = { _, _ -> },
) : PsiReferenceService {
  override fun references(
    element: PsiElement,
    context: PsiReferenceContext,
    targetHint: PsiElement?,
  ): List<PsiReference> {
    val result = ArrayList<PsiReference>()
    for (registration in registrar.registrations()) {
      appendFromProvider(registration, element, context, targetHint, result)
    }
    return Collections.unmodifiableList(result)
  }

  @Suppress("UNCHECKED_CAST")
  private fun appendFromProvider(
    registration: PsiReferenceProviderRegistration<out PsiElement>,
    element: PsiElement,
    context: PsiReferenceContext,
    targetHint: PsiElement?,
    output: MutableList<PsiReference>,
  ) {
    try {
      val typed = registration as PsiReferenceProviderRegistration<PsiElement>
      if (!typed.pattern.accepts(element, context)) return
      val references = typed.provider.references(element, context)
      references.forEach { reference ->
        if (!reference.element.isSamePsiElement(element)) {
          onFailure(
            registration.id,
            IllegalStateException(
              "Reference provider ${registration.id} returned a reference owned by another PSI element",
            ),
          )
        } else if (targetHint == null || typed.provider.acceptsTarget(targetHint)) {
          output += reference
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      try {
        onFailure(registration.id, error)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        // A diagnostic reporter must not break provider failure isolation.
      }
    }
  }
}

/** Contributor registration is transactional: failed registration rolls back prior providers. */
class PsiReferenceContributorRegistration(
  private val registrar: PsiReferenceRegistrar,
  private val contributorId: String,
  contributor: PsiReferenceContributor,
) : AutoCloseable {
  private val lock = Any()
  private val registeredIds = ArrayList<PsiReferenceProviderRegistration<out PsiElement>>()
  private var closed = false

  init {
    require(contributorId.isNotBlank())
    val trackingRegistrar = object : PsiReferenceRegistrar {
      override fun <T : PsiElement> register(registration: PsiReferenceProviderRegistration<T>) {
        synchronized(lock) {
          check(!closed) { "Reference contributor $contributorId is closed" }
          registrar.register(registration)
          registeredIds += registration
        }
      }

      override fun unregister(id: String): Boolean = registrar.unregister(id)

      override fun unregister(registration: PsiReferenceProviderRegistration<out PsiElement>): Boolean =
        registrar.unregister(registration)

      override fun registrations(): List<PsiReferenceProviderRegistration<out PsiElement>> =
        registrar.registrations()
    }

    try {
      contributor.registerReferenceProviders(trackingRegistrar)
    } catch (error: Throwable) {
      closeOwnedRegistrations(error)
      throw error
    }
  }

  override fun close() {
    val owned = synchronized(lock) {
      if (closed) return
      closed = true
      registeredIds.asReversed().toList().also { registeredIds.clear() }
    }
    var failure: Throwable? = null
    owned.forEach { registration ->
      try {
        registrar.unregister(registration)
      } catch (error: Throwable) {
        val first = failure
        if (first == null) failure = error
        else if (first !== error) first.addSuppressed(error)
      }
    }
    failure?.let { throw it }
  }

  private fun closeOwnedRegistrations(originalFailure: Throwable) {
    val owned = synchronized(lock) {
      closed = true
      registeredIds.asReversed().toList().also { registeredIds.clear() }
    }
    owned.forEach { registration ->
      try {
        registrar.unregister(registration)
      } catch (cleanupFailure: Throwable) {
        if (cleanupFailure !== originalFailure) originalFailure.addSuppressed(cleanupFailure)
      }
    }
  }
}
