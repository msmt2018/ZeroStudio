package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.provider.DocumentsContract
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidSafDocumentProvider(
  private val resolver: ContentResolver,
  override val id: String = "android-saf",
) : DocumentProvider {
  private val access = AndroidContentResolverAccess(resolver)

  override fun supports(source: DocumentSource): Boolean = source.uri.scheme.equals("content", true)

  override fun capabilities(source: DocumentSource): DocumentProviderCapabilities {
    val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
    val flags = access.query(uri).flags
    val writeFlag = DocumentsContract.Document.FLAG_SUPPORTS_WRITE.toLong()
    val writable = flags != null && flags and writeFlag != 0L
    return DocumentProviderCapabilities(
      read = CapabilitySupport.SUPPORTED,
      write = if (writable) CapabilitySupport.SUPPORTED else CapabilitySupport.UNSUPPORTED,
      seek = CapabilitySupport.UNSUPPORTED,
      metadata = CapabilitySupport.SUPPORTED,
      atomicReplace = CapabilitySupport.UNSUPPORTED,
      persistablePermission = CapabilitySupport.SUPPORTED,
      observeChanges = CapabilitySupport.UNKNOWN,
      durableSync = CapabilitySupport.UNKNOWN,
    )
  }

  override suspend fun metadata(source: DocumentSource): DocumentResourceMetadata = withContext(Dispatchers.IO) {
    val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
    val info = access.query(uri)
    val writeFlag = DocumentsContract.Document.FLAG_SUPPORTS_WRITE.toLong()
    val writable = info.flags != null && info.flags and writeFlag != 0L
    DocumentResourceMetadata(
      uri = source.uri,
      displayName = source.displayName ?: info.displayName,
      mimeType = source.mimeType ?: access.mimeType(uri),
      byteLength = info.byteLength,
      modifiedAtMillis = info.modifiedAtMillis,
      providerRevision = listOfNotNull(info.byteLength?.toString(), info.modifiedAtMillis?.toString()).joinToString(":").ifEmpty { null },
      isReadOnly = !writable,
    )
  }

  override suspend fun openInput(source: DocumentSource): DocumentInputHandle = withContext(Dispatchers.IO) {
    val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
    DocumentInputHandle(access.openInput(uri), metadata(source))
  }

  override suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle =
    withContext(Dispatchers.IO) {
      if (requireAtomicReplace) {
        throw DocumentIoFailure.AtomicReplaceUnavailable("SAF provider does not expose an atomic replace contract")
      }
      val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
      val metadata = metadata(source)
      if (metadata.isReadOnly) throw DocumentIoFailure.ReadOnlyResource(uri.toString())
      val stream = access.openOutput(uri)
      ManagedDocumentOutputHandle(
        metadata = metadata,
        output = stream,
        prepareAction = { stream.flush() },
        commitAction = { metadata(source) },
        abortAction = { runCatching { stream.close() } },
      )
    }
}