package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.ExternalDocumentChange
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter

class ExternalDocumentChangeMonitor(
  private val router: DefaultDocumentProviderRouter,
  private val metadataStore: DocumentIoMetadataStore,
  private val debouncer: ExternalChangeDebouncer = ExternalChangeDebouncer(),
) {
  suspend fun check(document: EditorDocument): ExternalDocumentChange? {
    val initial = metadataStore.get(document.id) ?: return null
    val key = document.id.value
    debouncer.signal(key)
    debouncer.awaitQuietPeriod(key)
    val source = com.zerostudio.idea.editor.api.document.DocumentSource(
      initial.resource.uri, initial.resource.displayName, initial.resource.mimeType,
    )
    val provider = router.resolve(source)
    val observed = provider.metadata(source)
    val oldRevision = initial.resource.providerRevision
    val changed = oldRevision != observed.providerRevision &&
      (oldRevision != null || observed.providerRevision != null)
    val changedBySize = initial.resource.byteLength != null && observed.byteLength != null &&
      initial.resource.byteLength != observed.byteLength
    val changedByTime = initial.resource.modifiedAtMillis != null && observed.modifiedAtMillis != null &&
      initial.resource.modifiedAtMillis != observed.modifiedAtMillis
    if (!changed && !changedBySize && !changedByTime) return null
    return ExternalDocumentChange(
      documentId = document.id,
      observedVersion = observed.providerRevision,
      observedSizeBytes = observed.byteLength,
      observedModifiedAtMillis = observed.modifiedAtMillis,
    )
  }
}