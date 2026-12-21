package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PsiStubRuntimeTest {
  private val identity = LanguageFileIdentity(
    documentId = DocumentId("stub-doc"),
    documentVersion = DocumentVersion(4L),
    languageId = "kotlin",
    frontendId = FrontendId("kotlin.frontend"),
    frontendRevision = "revision-4",
  )

  private fun records(version: Int = 2): List<PsiStubRecord> {
    val root = PsiStubId(identity, ElementId("file"), version)
    val declaration = PsiStubId(identity, ElementId("class"), version)
    val member = PsiStubId(identity, ElementId("function"), version)
    return listOf(
      PsiStubRecord(root, null, "file", null, null),
      PsiStubRecord(declaration, root, "class", "Sample", "sample.Sample"),
      PsiStubRecord(member, declaration, "function", "run", "sample.Sample.run"),
    )
  }

  @Test
  fun treeValidatesParentageAndReturnsBoundedChildren() {
    val tree = PsiStubTree(identity, 2, records())

    assertEquals("file", tree.root.kind)
    assertEquals(listOf("class"), tree.children(tree.root.id, 1).map { it.kind })
    assertThrows(IllegalArgumentException::class.java) {
      PsiStubTree(identity, 2, records().drop(1))
    }
  }

  @Test
  fun codecRoundTripsAndChecksExactRevision() {
    val tree = PsiStubTree(identity, 2, records())
    val encoded = PsiStubCodec.encode(tree)
    val decoded = PsiStubCodec.decode(encoded, identity, expectedStubVersion = 2)

    assertEquals(tree.records.map { it.id }, decoded.records.map { it.id })
    assertEquals(tree.records.map { it.qualifiedName }, decoded.records.map { it.qualifiedName })
    assertThrows(IllegalArgumentException::class.java) {
      PsiStubCodec.decode(encoded, identity.copy(frontendRevision = "different"), 2)
    }
  }

  @Test
  fun codecRejectsCorruptedPayload() {
    val encoded = PsiStubCodec.encode(PsiStubTree(identity, 2, records()))
    encoded[encoded.lastIndex - 9] = (encoded[encoded.lastIndex - 9].toInt() xor 0x40).toByte()

    assertThrows(IllegalArgumentException::class.java) {
      PsiStubCodec.decode(encoded, identity, 2)
    }
  }

  @Test
  fun indexReplacementIsAtomicAndRemovesOldNameEntries() = runBlocking {
    val index = DefaultPsiStubIndex()
    index.replaceFile(identity, records())
    assertEquals("Sample", index.findByName("kotlin", "Sample", 10).single().name)

    val replacement = records(version = 3).map { record ->
      if (record.name == "Sample") record.copy(name = "Renamed", qualifiedName = "sample.Renamed")
      else record
    }
    index.replaceFile(identity, replacement)

    assertNull(index.findByName("kotlin", "Sample", 10).firstOrNull())
    assertEquals("Renamed", index.findByName("kotlin", "Renamed", 10).single().name)
    assertEquals(1, index.fileCount())
    assertNotNull(index.tree(identity))
    index.removeFile(identity)
    assertEquals(0, index.fileCount())
    assertNull(index.findByName("kotlin", "Renamed", 10).firstOrNull())
  }
}
