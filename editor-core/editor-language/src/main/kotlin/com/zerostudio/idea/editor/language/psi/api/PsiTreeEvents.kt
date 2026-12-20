package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity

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

interface PsiTreeChangePublisher {
  fun subscribe(
    documentId: DocumentId? = null,
    listener: PsiTreeChangeListener,
  ): PsiTreeChangeSubscription

  fun publish(event: PsiTreeChangeEvent)
}
