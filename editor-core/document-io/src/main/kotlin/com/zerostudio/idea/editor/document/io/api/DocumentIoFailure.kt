package com.zerostudio.idea.editor.document.io.api

sealed class DocumentIoFailure(
  message: String,
  cause: Throwable? = null,
) : Exception(message, cause) {
  class UnsupportedProvider(val source: String) : DocumentIoFailure("No provider supports $source")
  class AmbiguousProvider(val source: String, val providerIds: List<String>) :
    DocumentIoFailure("Multiple providers support $source: $providerIds")
  class PermissionDenied(message: String, cause: Throwable? = null) :
    DocumentIoFailure(message, cause)
  class ReadOnlyResource(message: String) : DocumentIoFailure(message)
  class AtomicReplaceUnavailable(message: String) : DocumentIoFailure(message)
  class RevisionConflict(message: String) : DocumentIoFailure(message)
  class SourceChangedDuringOpen(message: String) : DocumentIoFailure(message)
  class InvalidState(message: String) : DocumentIoFailure(message)
  class CorruptData(message: String, cause: Throwable? = null) : DocumentIoFailure(message, cause)
}