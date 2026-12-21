package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementPage
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class PsiFileViewProviderLeaseTest {
  @Test
  fun providerCloseDefersSnapshotDisposalUntilLastLeaseIsReleased() {
    val snapshot = TrackingSnapshot()
    val file = snapshot.asPsiFile()
    val provider = SingleLanguagePsiFileViewProvider(
      physicalFile = null,
      baseLanguageId = "kotlin",
      basePsi = file,
    )

    val lease = provider.acquireSnapshot("kotlin")
    assertNotNull(lease)
    assertSame(snapshot, lease!!.snapshot)

    provider.close()

    assertEquals(0, snapshot.closeCount)
    assertThrows(IllegalStateException::class.java) { provider.psi("kotlin") }
    assertThrows(IllegalStateException::class.java) { provider.acquireSnapshot("kotlin") }

    lease.close()
    lease.close()

    assertEquals(1, snapshot.closeCount)
    assertThrows(IllegalStateException::class.java) { lease.snapshot }
  }

  @Test
  fun providerCloseDisposesUnleasedSnapshotsImmediately() {
    val snapshot = TrackingSnapshot()
    val provider = SingleLanguagePsiFileViewProvider(
      physicalFile = null,
      baseLanguageId = "kotlin",
      basePsi = snapshot.asPsiFile(),
    )

    provider.close()
    provider.close()

    assertEquals(1, snapshot.closeCount)
  }

  @Test
  fun unknownLanguageDoesNotCreateLease() {
    val snapshot = TrackingSnapshot()
    val provider = SingleLanguagePsiFileViewProvider(
      physicalFile = null,
      baseLanguageId = "kotlin",
      basePsi = snapshot.asPsiFile(),
    )

    assertNull(provider.acquireSnapshot("java"))
    provider.close()
    assertEquals(1, snapshot.closeCount)
  }

  private class TrackingSnapshot : LanguageStructureSnapshot {
    override val identity = LanguageFileIdentity(
      documentId = DocumentId("lease-document"),
      documentVersion = DocumentVersion(1L),
      languageId = "kotlin",
      frontendId = FrontendId("lease.frontend"),
      frontendRevision = "1",
    )
    override val rootId = ElementId("root")
    override val isComplete = true
    var closeCount = 0
      private set

    override fun find(id: ElementId): LanguageElement? = null

    override fun children(parentId: ElementId, offset: Long, limit: Int): ElementPage {
      require(offset >= 0L)
      require(limit > 0)
      return ElementPage(parentId, offset, emptyList(), null, true)
    }

    override fun close() {
      closeCount++
    }
  }
}
