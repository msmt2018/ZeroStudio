package com.zerostudio.idea.editor.language.psi

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Project-owned extension registry. Registrations are immutable snapshots with deterministic
 * priority/order semantics; closing a registration prevents it from appearing in future snapshots.
 */
class PsiExtensionRegistry {
  private val sequence = AtomicLong()
  private val entries = CopyOnWriteArrayList<Entry<*>>()

  data class Registration internal constructor(private val closeAction: () -> Unit) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    override fun close() { if (closed.compareAndSet(false, true)) closeAction() }
  }

  private data class Entry<T : Any>(
    val id: String,
    val priority: Int,
    val order: Long,
    val projectFilter: ((PsiProject) -> Boolean)?,
    val value: T,
    val active: AtomicBoolean = AtomicBoolean(true),
  )

  @Synchronized
  fun <T : Any> register(
    id: String,
    value: T,
    priority: Int = 0,
    projectFilter: ((PsiProject) -> Boolean)? = null,
  ): Registration {
    require(id.isNotBlank())
    require(entries.none { it.id == id && it.active.get() }) { "Duplicate extension ID: $id" }
    val entry = Entry(id, priority, sequence.getAndIncrement(), projectFilter, value)
    entries.add(entry)
    return Registration { entry.active.set(false); entries.remove(entry) }
  }

  fun <T : Any> extensions(type: Class<T>, project: PsiProject? = null): List<T> =
    entries.asSequence()
      .filter { it.active.get() && type.isInstance(it.value) }
      .filter { project == null || it.projectFilter == null || it.projectFilter.invoke(project) }
      .sortedWith(compareByDescending<Entry<*>> { it.priority }.thenBy { it.order })
      .map { type.cast(it.value) }
      .toList()

  fun <T : Any> first(type: Class<T>, project: PsiProject? = null, predicate: (T) -> Boolean): T? =
    extensions(type, project).firstOrNull(predicate)

  @Synchronized
  fun clear() {
    entries.forEach { it.active.set(false) }
    entries.clear()
  }
}
