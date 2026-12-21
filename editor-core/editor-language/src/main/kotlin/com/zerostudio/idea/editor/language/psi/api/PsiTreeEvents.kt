package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

enum class PsiTreeChangeKind {
  STRUCTURE_REPLACED,
  CHILDREN_CHANGED,
  ELEMENT_ADDED,
  ELEMENT_REMOVED,
  ELEMENT_REPLACED,
  ELEMENT_MOVED,
  PROPERTY_CHANGED,
  DOCUMENT_INVALIDATED,
}

data class PsiTreeChangeEvent(
  val kind: PsiTreeChangeKind,
  val fileIdentity: LanguageFileIdentity,
  val previousVersion: DocumentVersion?,
  val currentVersion: DocumentVersion,
  val parentId: ElementId? = null,
  val elementId: ElementId? = null,
  val oldParentId: ElementId? = null,
  val newParentId: ElementId? = null,
  val propertyName: String? = null,
  val oldValue: String? = null,
  val newValue: String? = null,
) {
  init {
    require(propertyName == null || propertyName.isNotBlank())
    require(kind != PsiTreeChangeKind.PROPERTY_CHANGED || propertyName != null)
    require(kind != PsiTreeChangeKind.ELEMENT_MOVED || (oldParentId != null && newParentId != null))
    require(kind != PsiTreeChangeKind.ELEMENT_ADDED || elementId != null)
    require(kind != PsiTreeChangeKind.ELEMENT_REMOVED || elementId != null)
    require(kind != PsiTreeChangeKind.ELEMENT_REPLACED || elementId != null)
  }

  val documentId: DocumentId get() = fileIdentity.documentId
}

/** Receives committed structure changes only; events never expose mutable parser internals. */
fun interface PsiTreeChangeListener {
  fun onTreeChanged(event: PsiTreeChangeEvent)
}

fun interface PsiTreeChangeSubscription : AutoCloseable {
  override fun close()
}

interface PsiTreeChangePublisher : AutoCloseable {
  fun subscribe(
    documentId: DocumentId? = null,
    listener: PsiTreeChangeListener,
  ): PsiTreeChangeSubscription

  fun publish(event: PsiTreeChangeEvent)

  override fun close()
}

/**
 * Ordered, reentrancy-safe event publisher.
 *
 * A single drainer delivers events in enqueue order. A listener that publishes another event only
 * appends it; the nested event is delivered after all listeners have received the current event.
 * Listener failures are isolated and forwarded to [listenerFailureHandler]. Subscriptions are
 * independently closeable and document-filtered.
 */
class DefaultPsiTreeChangePublisher(
  private val listenerFailureHandler: (Throwable) -> Unit = {},
) : PsiTreeChangePublisher {
  private class Entry(
    val documentId: DocumentId?,
    val listener: PsiTreeChangeListener,
  ) {
    val active = AtomicBoolean(true)
  }

  private val lock = Any()
  private val listeners = CopyOnWriteArrayList<Entry>()
  private val pending = ArrayDeque<PsiTreeChangeEvent>()
  private var dispatching = false
  private var closed = false

  override fun subscribe(
    documentId: DocumentId?,
    listener: PsiTreeChangeListener,
  ): PsiTreeChangeSubscription {
    val entry = Entry(documentId, listener)
    synchronized(lock) {
      check(!closed) { "PSI tree change publisher is closed" }
      listeners += entry
    }
    return PsiTreeChangeSubscription {
      if (entry.active.compareAndSet(true, false)) listeners.remove(entry)
    }
  }

  override fun publish(event: PsiTreeChangeEvent) {
    val shouldDrain = synchronized(lock) {
      check(!closed) { "PSI tree change publisher is closed" }
      pending.addLast(event)
      if (dispatching) false else {
        dispatching = true
        true
      }
    }
    if (!shouldDrain) return

    while (true) {
      val next = synchronized(lock) {
        if (closed) pending.clear()
        val value = pending.pollFirst()
        if (value == null) dispatching = false
        value
      } ?: return

      listeners.forEach { entry ->
        if (!entry.active.get()) return@forEach
        if (entry.documentId != null && entry.documentId != next.documentId) return@forEach
        try {
          entry.listener.onTreeChanged(next)
        } catch (error: Throwable) {
          try {
            listenerFailureHandler(error)
          } catch (_: Throwable) {
            // Error reporting must not break delivery to unrelated listeners.
          }
        }
      }
    }
  }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      pending.clear()
      listeners.forEach { it.active.set(false) }
      listeners.clear()
    }
  }
}
