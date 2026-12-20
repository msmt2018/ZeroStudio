package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.ExternalDocumentChange
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
import com.zerostudio.idea.editor.document.io.provider.DefaultDocumentProviderRouter

class ExternalDocumentChangeMonitor(
  private val router: DefaultDocumentProviderRouter,
  private val metadataStore: DocumentIoMetadataStore,
  private val debouncer: ExternalChangeDebouncer = ExternalChangeDebouncer(),
  private val runtime: DocumentIoRuntime = DocumentIoRuntime(),
  private val fingerprintCalculator: suspend (java.io.InputStream) -> ExternalDocumentFingerprint =
    { ExternalFingerprintCalculator.calculate(it, runtime = runtime) },
) {
  suspend fun check(document: EditorDocument): ExternalDocumentChange? {
    val initial = metadataStore.get(document.id) ?: return null
    val key = document.id.value
    debouncer.signal(key)
    debouncer.awaitQuietPeriod(key)
    val source = DocumentSource(
      initial.resource.uri, initial.resource.displayName, initial.resource.mimeType,
    )
    val provider = router.resolve(source)
    val observed = provider.metadata(source)
    val observationPolicy = ExternalObservationPolicy.resolve(provider.capabilities(source))
    val oldRevision = initial.resource.providerRevision
    val changedByRevision = oldRevision != observed.providerRevision &&
      (oldRevision != null || observed.providerRevision != null)
    val changedBySize = initial.resource.byteLength != null && observed.byteLength != null &&
      initial.resource.byteLength != observed.byteLength
    val changedByTime = initial.resource.modifiedAtMillis != null && observed.modifiedAtMillis != null &&
      initial.resource.modifiedAtMillis != observed.modifiedAtMillis
    var changedByFingerprint = false
    if (observationPolicy.fingerprintFallback &&
      !changedByRevision && !changedBySize && !changedByTime &&
      initial.sourceFingerprintSha256 != null && initial.sourceFingerprintBytes != null) {
      val fingerprint = provider.openInput(source).use { handle ->
        fingerprintCalculator(handle.stream)
      }
      changedByFingerprint = fingerprint.digestHex != initial.sourceFingerprintSha256 ||
        fingerprint.bytesRead != initial.sourceFingerprintBytes
    }
    if (!changedByRevision && !changedBySize && !changedByTime && !changedByFingerprint) return null
    return ExternalDocumentChange(
      documentId = document.id,
      observedVersion = observed.providerRevision,
      observedSizeBytes = observed.byteLength ?: initial.sourceFingerprintBytes,
      observedModifiedAtMillis = observed.modifiedAtMillis,
    )
  }
}
