package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.language.psi.api.PsiElement
import com.zerostudio.idea.editor.language.psi.api.PsiStub
import com.zerostudio.idea.editor.language.psi.api.PsiStubElementTypeRegistry
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.ArrayDeque
import java.util.Collections

/**
 * Rehydrates typed Stub objects on demand from compact persisted records.
 *
 * Only elements represented by Stub records are resolved. Non-Stub PSI descendants are not
 * traversed or materialized, and the caller retains ownership of every returned PSI facade.
 */
class DefaultPsiStubTreeMaterializer(
  private val elementTypes: PsiStubElementTypeRegistry,
) {
  suspend fun materialize(
    tree: PsiStubTree,
    resolver: suspend (PsiStubRecord) -> PsiElement?,
  ): Map<PsiStubId, PsiStub> {
    val context = currentCoroutineContext()
    context.ensureActive()
    val recordsByParent = LinkedHashMap<PsiStubId, MutableList<PsiStubRecord>>()
    tree.records.forEach { record ->
      record.parentId?.let { parent ->
        recordsByParent.getOrPut(parent) { ArrayList() }.add(record)
      }
    }

    val materialized = LinkedHashMap<PsiStubId, PsiStub>(tree.records.size)
    val pending = ArrayDeque<PsiStubRecord>()
    pending.addLast(tree.root)

    while (pending.isNotEmpty()) {
      context.ensureActive()
      val record = pending.removeFirst()
      val parent = record.parentId?.let { parentId ->
        materialized[parentId]
          ?: throw IllegalStateException(
            "Stub parent was not materialized: ${parentId.elementId.value}",
          )
      }
      val type = elementTypes.findByKind(tree.fileIdentity.languageId, record.kind)
        ?: throw IllegalStateException(
          "No Stub element type registered for ${tree.fileIdentity.languageId}/${record.kind}",
        )
      require(type.stubVersion == tree.stubVersion) {
        "Registered Stub element type version does not match the persisted tree"
      }
      val element = resolver(record)
        ?: throw IllegalStateException(
          "PSI element ${record.id.elementId.value} could not be resolved for Stub materialization",
        )
      context.ensureActive()
      require(element.isValid) {
        "Resolved PSI element ${record.id.elementId.value} is no longer valid"
      }
      val stub = type.decode(record, element, parent)
      require(stub.id == record.id)
      require(stub.parentId == record.parentId)
      check(materialized.put(record.id, stub) == null) {
        "Duplicate materialized Stub identity: ${record.id.elementId.value}"
      }
      recordsByParent[record.id].orEmpty().forEach { child -> pending.addLast(child) }
    }

    require(materialized.size == tree.records.size) {
      "Stub materialization did not produce the complete tree"
    }
    context.ensureActive()
    return Collections.unmodifiableMap(materialized)
  }
}
