package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.DocumentInputHandle
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle
import com.zerostudio.idea.editor.document.io.api.DocumentProvider
import com.zerostudio.idea.editor.document.io.api.DocumentProviderCapabilities
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.URI

class DocumentOpenConsistencyGuardTest {
  @Test fun rejectsProviderRevisionChangedDuringOpen() = runBlocking {
    val source = DocumentSource(URI("mem://workspace/file.txt"))
    val provider = object : DocumentProvider {
      override val id = "test"
      override fun supports(source: DocumentSource) = true
      override fun capabilities(source: DocumentSource) = DocumentProviderCapabilities()
      override suspend fun metadata(source: DocumentSource) =
        DocumentResourceMetadata(source.uri, providerRevision = "revision-2")
      override suspend fun openInput(source: DocumentSource) =
        DocumentInputHandle(ByteArrayInputStream(byteArrayOf()), DocumentResourceMetadata(source.uri))
      override suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle =
        error("not used")
    }
    try {
      DocumentOpenConsistencyGuard().verify(
        provider,
        source,
        DocumentResourceMetadata(source.uri, providerRevision = "revision-1"),
      )
      fail("Expected source mutation rejection")
    } catch (_: DocumentIoFailure.SourceChangedDuringOpen) {
      Unit
    }
  }
}