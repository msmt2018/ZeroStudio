package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** Reference-bearing expression contract for language frontends. */
interface PsiReferenceExpression : PsiReferenceElement {
  val reference: PsiReference
  override fun references(): List<PsiReference> = listOf(reference)
}

/** Convenience listener with overridable callbacks for each committed tree-change category. */
open class PsiTreeChangeAdapter : PsiTreeChangeListener {
  final override fun onTreeChanged(event: PsiTreeChangeEvent) {
    when (event.kind) {
      PsiTreeChangeKind.STRUCTURE_REPLACED -> onStructureReplaced(event)
      PsiTreeChangeKind.CHILDREN_CHANGED -> onChildrenChanged(event)
      PsiTreeChangeKind.ELEMENT_ADDED -> onElementAdded(event)
      PsiTreeChangeKind.ELEMENT_REMOVED -> onElementRemoved(event)
      PsiTreeChangeKind.ELEMENT_REPLACED -> onElementReplaced(event)
      PsiTreeChangeKind.ELEMENT_MOVED -> onElementMoved(event)
      PsiTreeChangeKind.PROPERTY_CHANGED -> onPropertyChanged(event)
      PsiTreeChangeKind.DOCUMENT_INVALIDATED -> onDocumentInvalidated(event)
    }
  }

  open fun onStructureReplaced(event: PsiTreeChangeEvent) = Unit
  open fun onChildrenChanged(event: PsiTreeChangeEvent) = Unit
  open fun onElementAdded(event: PsiTreeChangeEvent) = Unit
  open fun onElementRemoved(event: PsiTreeChangeEvent) = Unit
  open fun onElementReplaced(event: PsiTreeChangeEvent) = Unit
  open fun onElementMoved(event: PsiTreeChangeEvent) = Unit
  open fun onPropertyChanged(event: PsiTreeChangeEvent) = Unit
  open fun onDocumentInvalidated(event: PsiTreeChangeEvent) = Unit
}

/** Stable stub identity; a stub is metadata, not a retained syntax-tree node. */
data class PsiStubId(
  val fileIdentity: LanguageFileIdentity,
  val elementId: ElementId,
  val stubVersion: Int,
) {
  init { require(stubVersion > 0) }
}

/** Compact serializable metadata used to rebuild declaration indexes without loading full PSI. */
data class PsiStubRecord(
  val id: PsiStubId,
  val parentId: PsiStubId?,
  val kind: String,
  val name: String?,
  val qualifiedName: String?,
  val attributes: Map<String, String> = emptyMap(),
) {
  init {
    require(kind.isNotBlank())
    require(name == null || name.isNotBlank())
    require(qualifiedName == null || qualifiedName.isNotBlank())
  }
}

/** Storage boundary for persistent or in-memory language stubs. */
interface PsiStubIndex {
  suspend fun findByName(languageId: String, name: String, limit: Int): List<PsiStubRecord>
  suspend fun findByQualifiedName(languageId: String, qualifiedName: String, limit: Int): List<PsiStubRecord>
  suspend fun findChildren(parent: PsiStubId, limit: Int): List<PsiStubRecord>
  suspend fun replaceFile(fileIdentity: LanguageFileIdentity, records: List<PsiStubRecord>)
  suspend fun removeFile(fileIdentity: LanguageFileIdentity)
}

/** Language adapter creates compact stubs from the neutral structure snapshot. */
fun interface PsiStubBuilder {
  suspend fun build(file: PsiFile, maxRecords: Int): List<PsiStubRecord>
}

/** Search index adapter resolves a stub back to a current PSI element lazily. */
fun interface PsiStubResolver {
  suspend fun resolve(stub: PsiStubRecord): PsiElement?
}

/** Explicit adapter capabilities allow unsupported operations to be detected, not guessed. */
data class PsiImplementationCapabilities(
  val fileCreation: Boolean = false,
  val referenceResolution: Boolean = false,
  val scopeProcessing: Boolean = false,
  val injection: Boolean = false,
  val stubs: Boolean = false,
  val search: Boolean = false,
) {
  init {
    require(!search || stubs)
  }
}

/** Pluggable implementation boundary for language-specific PSI semantics. */
interface PsiImplementationAdapter : AutoCloseable {
  val id: String
  val languageIds: Set<String>
  val capabilities: PsiImplementationCapabilities

  fun supports(languageId: String): Boolean =
    "*" in languageIds || languageId in languageIds

  override fun close()
}

/** Registry contract for deterministic adapter selection. */
interface PsiImplementationAdapterRegistry {
  fun register(adapter: PsiImplementationAdapter, priority: Int = 0): PsiAdapterRegistration
  fun find(languageId: String): PsiImplementationAdapter?
  fun all(): List<PsiImplementationAdapter>
  fun unregister(id: String): Boolean
}

fun interface PsiAdapterRegistration : AutoCloseable {
  override fun close()
}

/** Thread-safe registry; higher priority wins and ties are resolved by adapter ID. */
class DefaultPsiImplementationAdapterRegistry : PsiImplementationAdapterRegistry {
  private data class Entry(val adapter: PsiImplementationAdapter, val priority: Int)
  private val entries = ConcurrentHashMap<String, Entry>()

  override fun register(
    adapter: PsiImplementationAdapter,
    priority: Int,
  ): PsiAdapterRegistration {
    require(adapter.id.isNotBlank())
    require(adapter.languageIds.isNotEmpty())
    require(adapter.languageIds.none { it.isBlank() })
    val entry = Entry(adapter, priority)
    check(entries.putIfAbsent(adapter.id, entry) == null) {
      "PSI adapter already registered: ${adapter.id}"
    }
    return PsiAdapterRegistration {
      val removed = java.util.concurrent.atomic.AtomicBoolean(false)
      entries.computeIfPresent(adapter.id) { _, current ->
        if (current === entry) {
          removed.set(true)
          null
        } else {
          current
        }
      }
      if (removed.get()) adapter.close()
    }
  }

  override fun find(languageId: String): PsiImplementationAdapter? {
    require(languageId.isNotBlank())
    return entries.values
      .asSequence()
      .filter { it.adapter.supports(languageId) }
      .sortedWith(compareByDescending<Entry> { it.priority }.thenBy { it.adapter.id })
      .firstOrNull()
      ?.adapter
  }

  override fun all(): List<PsiImplementationAdapter> =
    Collections.unmodifiableList(
      entries.values
        .sortedWith(compareByDescending<Entry> { it.priority }.thenBy { it.adapter.id })
        .map { it.adapter },
    )

  override fun unregister(id: String): Boolean {
    val removed = entries.remove(id) ?: return false
    removed.adapter.close()
    return true
  }
}
