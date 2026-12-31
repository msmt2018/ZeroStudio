package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.provider.DocumentsContract
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Android SAF/ContentResolver document provider.
 *
 * Pass [stagingDirectory] (typically `context.cacheDir`) so writes are encoded into a temporary
 * file first and only streamed into ContentResolver during commit, preventing encoding errors or
 * cancellation from truncating the target document. Generic ContentResolver writes still cannot
 * guarantee OS-level atomic replacement, so [requireAtomicReplace] remains unsupported.
 */
class AndroidSafDocumentProvider(
  private val resolver: ContentResolver,
  override val id: String = "android-saf",
  private val stagingDirectory: File? = null,
) : DocumentProvider {
  private val access = AndroidContentResolverAccess(resolver)

  override fun supports(source: DocumentSource): Boolean = source.uri.scheme.equals("content", true)

  override fun capabilities(source: DocumentSource): DocumentProviderCapabilities =
    DocumentProviderCapabilities(
      read = CapabilitySupport.SUPPORTED,
      write = CapabilitySupport.UNKNOWN,
      seek = CapabilitySupport.UNSUPPORTED,
      metadata = CapabilitySupport.SUPPORTED,
      atomicReplace = CapabilitySupport.UNSUPPORTED,
      persistablePermission = CapabilitySupport.SUPPORTED,
      observeChanges = CapabilitySupport.UNKNOWN,
      durableSync = CapabilitySupport.UNKNOWN,
    )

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
      providerRevision = listOfNotNull(
        info.byteLength?.toString(),
        info.modifiedAtMillis?.toString(),
      ).joinToString(":").ifEmpty { null },
      isReadOnly = !writable,
    )
  }

  override suspend fun openInput(source: DocumentSource): DocumentInputHandle = withContext(Dispatchers.IO) {
    val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
    val resource = metadata(source)
    DocumentInputHandle(access.openInput(uri), resource)
  }

  override suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle =
    withContext(Dispatchers.IO) {
      if (requireAtomicReplace) {
        throw DocumentIoFailure.AtomicReplaceUnavailable("SAF provider does not expose an atomic replace contract")
      }
      val uri = AndroidUriDocumentSourceMapper.toAndroidUri(source)
      val resource = metadata(source)
      if (resource.isReadOnly) throw DocumentIoFailure.ReadOnlyResource(uri.toString())

      val stagingDir = stagingDirectory
      if (stagingDir == null) {
        val stream = access.openOutput(uri)
        return@withContext ManagedDocumentOutputHandle(
          metadata = resource,
          output = stream,
          prepareAction = { stream.flush() },
          commitAction = { metadata(source) },
          abortAction = { runCatching { stream.close() } },
        )
      }

      stagingDir.mkdirs()
      val stagedFile = File(stagingDir, "saf-stage-${UUID.randomUUID()}.tmp")
      val stagedStream = FileOutputStream(stagedFile)
      ManagedDocumentOutputHandle(
        metadata = resource,
        output = stagedStream,
        prepareAction = { stagedStream.fd.sync() },
        commitAction = {
          withContext(Dispatchers.IO) {
            try {
              FileInputStream(stagedFile).use { input ->
                access.openOutput(uri).use { target ->
                  val buffer = ByteArray(128 * 1024)
                  while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) target.write(buffer, 0, count)
                  }
                  target.flush()
                }
              }
              metadata(source)
            } finally {
              runCatching { stagedFile.delete() }
            }
          }
        },
        abortAction = { withContext(Dispatchers.IO) { runCatching { stagedFile.delete() } } },
        closeAction = { runCatching { stagedFile.delete() } },
      )
    }
}