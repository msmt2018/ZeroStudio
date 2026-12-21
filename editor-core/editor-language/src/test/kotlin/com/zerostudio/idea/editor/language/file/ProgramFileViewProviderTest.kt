package com.zerostudio.idea.editor.language.file

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramFileViewProviderTest {
  private val kotlin = LanguageDescriptor(
    id = LanguageId("kotlin"),
    displayName = "Kotlin",
    fileExtensions = setOf("kt", "kts"),
  )

  @Test
  fun createsOneRootViewWithoutCopyingDocumentIdentity() {
    val snapshot = TestSnapshot()
    val source = DocumentSource(URI("file:///workspace/src/Main.kt"))
    val provider = ProgramFileViewProviderFactory().create(source, kotlin, snapshot)

    assertEquals(snapshot.documentId, provider.documentId)
    assertEquals(snapshot.version, provider.documentVersion)
    assertEquals("Main.kt", provider.rootFile.name)
    assertSame(provider.rootFile, provider.findView(kotlin.id))
    assertNull(provider.findView(LanguageId("java")))
    assertEquals(listOf(provider.rootFile), provider.allFiles())
    provider.close()
    assertTrue(snapshot.closed)
  }

  @Test
  fun providerCloseIsIdempotentAndClosesItsSnapshotLeaseOnce() {
    val snapshot = TestSnapshot()
    val provider = ProgramFileViewProviderFactory().create(
      DocumentSource(URI("file:///workspace/Main.kt")),
      kotlin,
      snapshot,
    )

    provider.close()
    provider.close()

    assertEquals(1, snapshot.closeCount)
  }

  @Test
  fun programFileRejectsReadsAfterClose() {
    val snapshot = TestSnapshot()
    val provider = ProgramFileViewProviderFactory().create(
      DocumentSource(URI("file:///workspace/Main.kt")),
      kotlin,
      snapshot,
    )
    val file = provider.rootFile

    file.close()

    assertTrue(runCatching {
      kotlinx.coroutines.runBlocking {
        file.read(TextRange(TextOffset(0), TextOffset(0)))
      }
    }.isFailure)
  }

  @Test
  fun sourceDisplayNameTakesPrecedenceOverUriPath() {
    val provider = ProgramFileViewProviderFactory().create(
      DocumentSource(URI("file:///workspace/Main.kt"), displayName = "Renamed.kt"),
      kotlin,
      TestSnapshot(),
    )

    assertEquals("Renamed.kt", provider.rootFile.name)
    provider.close()
  }

  private class TestSnapshot : DocumentSnapshot {
    override val documentId = DocumentId("program-file-test")
    override val version = DocumentVersion(3)
    override val byteLength = 12L
    override val lineCount = 1L
    override val metadata = DocumentMetadata()
    var closeCount = 0
    val closed: Boolean get() = closeCount > 0

    override suspend fun readBounded(range: TextRange, maxBytes: Int) =
      TextChunk(range, "hello world!", true)

    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ) = TextCoordinate(0, 0, encoding)

    override fun close() {
      closeCount++
    }
  }
}
