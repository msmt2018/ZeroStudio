package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/** Scope processor control flow. */
enum class PsiScopeProcessorEvent {
  CONTINUE,
  STOP,
  CHANGE_LEVEL,
}

/** Processor used by language frontends to expose declarations in lexical scope order. */
fun interface PsiScopeProcessor {
  /** Returns false to stop the complete scope walk. */
  fun execute(element: PsiElement, state: PsiResolveState): Boolean

  /** Allows a processor to carry immutable state from one declaration to the next. */
  fun stateFor(element: PsiElement, current: PsiResolveState): PsiResolveState = current

  /** Controls whether processing continues in this level, the parent level, or stops. */
  fun event(element: PsiElement, state: PsiResolveState): PsiScopeProcessorEvent =
    PsiScopeProcessorEvent.CONTINUE
}

/** Immutable processor state; values are copied to prevent accidental cross-resolution mutation. */
class PsiResolveState(values: Map<String, Any?> = emptyMap()) {
  private val data = Collections.unmodifiableMap(LinkedHashMap(values))
  operator fun get(key: String): Any? = data[key]
  fun with(key: String, value: Any?): PsiResolveState =
    PsiResolveState(LinkedHashMap(data).apply { put(key, value) })
  fun asMap(): Map<String, Any?> = data
}

data class PsiResolveRequest(
  val reference: PsiReference,
  val incompleteCode: Boolean = false,
  val maxCandidates: Int = 256,
)

data class PsiResolveOutcome(
  val results: List<PsiResolveResult>,
  val isComplete: Boolean,
) {
  init {
    require(results.size >= 0)
  }
}

/** Frontend-backed semantic resolver. */
interface PsiResolveHelper {
  fun resolve(request: PsiResolveRequest): PsiResolveOutcome

  fun isReferenceTo(reference: PsiReference, target: PsiElement): Boolean =
    reference.isReferenceTo(target)

  fun getReferencedElement(reference: PsiReference): PsiElement? = reference.resolve()
}

/** Monotonic counters allow caches to invalidate without retaining whole PSI trees. */
interface PsiModificationTracker {
  val globalCount: Long
  fun countFor(documentId: DocumentId): Long
  fun subscribe(listener: (PsiModificationEvent) -> Unit): PsiModificationSubscription
}

data class PsiModificationEvent(
  val documentId: DocumentId,
  val previousCount: Long,
  val currentCount: Long,
  val fileIdentity: LanguageFileIdentity?,
)

fun interface PsiModificationSubscription : AutoCloseable {
  override fun close()
}

/** Thread-safe tracker implementation suitable for workspace-scoped service composition. */
class DefaultPsiModificationTracker : PsiModificationTracker, AutoCloseable {
  private class ListenerEntry(val listener: (PsiModificationEvent) -> Unit) {
    val active = java.util.concurrent.atomic.AtomicBoolean(true)
  }

  private val global = AtomicLong(0L)
  private val documentCounts = java.util.concurrent.ConcurrentHashMap<DocumentId, AtomicLong>()
  private val listeners = java.util.concurrent.CopyOnWriteArrayList<ListenerEntry>()
  private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

  override val globalCount: Long get() = global.get()

  override fun countFor(documentId: DocumentId): Long =
    documentCounts[documentId]?.get() ?: 0L

  fun advance(documentId: DocumentId, identity: LanguageFileIdentity? = null): Long {
    check(!closed.get()) { "PSI modification tracker is closed" }
    val counter = documentCounts.computeIfAbsent(documentId) { AtomicLong(0L) }
    val current = counter.updateAndGet { Math.addExact(it, 1L) }
    val previous = current - 1L
    global.updateAndGet { Math.addExact(it, 1L) }
    val event = PsiModificationEvent(documentId, previous, current, identity)
    listeners.forEach { entry ->
      if (!entry.active.get()) return@forEach
      try {
        entry.listener(event)
      } catch (_: Throwable) {
        // A tracker observer must not prevent other observers from receiving invalidation.
      }
    }
    return current
  }

  override fun subscribe(listener: (PsiModificationEvent) -> Unit): PsiModificationSubscription {
    check(!closed.get()) { "PSI modification tracker is closed" }
    val entry = ListenerEntry(listener)
    listeners += entry
    if (closed.get() && entry.active.compareAndSet(true, false)) {
      listeners.remove(entry)
      throw IllegalStateException("PSI modification tracker is closed")
    }
    return PsiModificationSubscription {
      if (entry.active.compareAndSet(true, false)) listeners.remove(entry)
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    listeners.forEach { it.active.set(false) }
    listeners.clear()
    documentCounts.clear()
  }
}

/** Element-relative range manipulation contract. */
interface PsiElementManipulator<T : PsiElement> {
  fun getRangeInElement(element: T): TextRange

  fun handleContentChange(
    element: T,
    rangeInElement: TextRange,
    newContent: CharSequence,
  ): PsiEditPlan
}

/** Immutable edit intent. It is applied by document-engine transactions, never by PSI directly. */
data class PsiEditPlan(
  val documentId: DocumentId,
  val expectedVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val range: TextRange,
  val replacement: String,
  val reason: String,
) {
  init {
    require(reason.isNotBlank())
  }
}

/** File-relative range handle tied to a specific document revision. */
data class PsiFileRange(
  val documentId: DocumentId,
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val range: TextRange,
  val elementId: com.zerostudio.idea.editor.language.api.ElementId? = null,
) {
  init {
    require(range.start.byteOffset >= 0L)
  }
}
