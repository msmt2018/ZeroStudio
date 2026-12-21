package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PsiStubPersistenceStoreTest {
  private val identity = LanguageFileIdentity(
    DocumentId("stub-persistence-doc"),
    DocumentVersion(7L),
    "kotlin",
    FrontendId("kotlin.frontend"),
    "revision-7",
  )

  private fun tree(): PsiStubTree {
    val root = PsiStubId(identity, ElementId("root"), 4)
    val declaration = PsiStubId(identity, ElementId("declaration"), 4)
    return PsiStubTree(
      identity,
      4,
      listOf(
        PsiStubRecord(root, null, "file", null, null),
        PsiStubRecord(declaration, root, "class", "Persisted", "sample.Persisted"),
      ),
    )
  }

  @Test
  fun persistsAndRestoresExactRevision() {
    val directory = Files.createTempDirectory("psi-stubs-test")
    try {
      val store = FilePsiStubPersistenceStore(directory)
      store.save(tree())

      val restored = store.load(identity, 4)

      assertNotNull(restored)
      assertEquals(tree().records.map { it.id }, restored!!.records.map { it.id })
      assertNull(store.load(identity.copy(frontendRevision = "different"), 4))
      store.remove(identity)
      assertNull(store.load(identity, 4))
    } finally {
      directory.toFile().deleteRecursively()
    }
  }

  @Test
  fun rejectsWrongStubVersionWithoutChangingStoredBytes() {
    val directory = Files.createTempDirectory("psi-stubs-version-test")
    try {
      val store = FilePsiStubPersistenceStore(directory)
      store.save(tree())
      val before = Files.list(directory).use { stream ->
        Files.readAllBytes(stream.findFirst().orElseThrow())
      }

      org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
        store.load(identity, 5)
      }

      val after = Files.list(directory).use { stream ->
        Files.readAllBytes(stream.findFirst().orElseThrow())
      }
      assertEquals(before.toList(), after.toList())
    } finally {
      directory.toFile().deleteRecursively()
    }
  }
}
