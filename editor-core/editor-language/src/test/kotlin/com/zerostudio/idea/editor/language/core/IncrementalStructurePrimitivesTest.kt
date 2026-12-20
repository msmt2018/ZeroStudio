package com.zerostudio.idea.editor.language.core

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementCategory
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementKindId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageToken
import com.zerostudio.idea.editor.language.api.TokenKindId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalStructurePrimitivesTest {
  @Test
  fun structureDeltaRequiresExactPriorIdentityAndStableFrontendRevision() {
    val previous = identity(version = 1)
    val current = identity(version = 2)
    val delta = StructureDelta(
      previous = previous,
      current = current,
      edits = listOf(
        TextEditSpan(range(2, 4), range(2, 6)),
        TextEditSpan(range(8, 8), range(10, 12)),
      ),
      invalidatedElementIds = setOf(ElementId("node.old")),
    )

    assertTrue(delta.canApplyTo(previous))
    assertFalse(delta.canApplyTo(current))
    assertEquals(2, delta.edits.size)
    assertTrue(ElementId("node.old") in delta.invalidatedElementIds)
  }

  @Test
  fun frontendRevisionChangeRequiresFullReparse() {
    val previous = identity(version = 1)
    val current = previous.copy(
      documentVersion = DocumentVersion(2),
      frontendRevision = "frontend-2",
    )

    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      StructureDelta(previous, current, emptyList(), emptySet())
    }
    assertTrue(StructureDelta.fullReparse(previous, current).requiresFullReparse)
  }

  @Test
  fun rangeIndexFindsOverlappingAndSmallestContainingElements() {
    val outer = element("outer", 0, 20)
    val middle = element("middle", 3, 15)
    val inner = element("inner", 5, 9)
    val unrelated = element("unrelated", 22, 30)
    val index = ElementRangeIndex(listOf(outer, middle, inner, unrelated))

    assertEquals(
      listOf("outer", "middle", "inner"),
      index.intersecting(range(4, 10)).map { it.id.value },
    )
    assertSame(inner, index.smallestContaining(range(6, 8)))
    assertNull(index.smallestContaining(range(21, 22)))
  }

  @Test
  fun tokenCursorSeeksByEndOffsetAndReturnsBoundedPages() {
    val tokens = listOf(
      token(0, 2),
      token(2, 5),
      token(8, 10),
      token(10, 12),
    )
    val cursor = TokenCursor(tokens)

    assertEquals(0L, cursor.peek()?.range?.start?.byteOffset)
    cursor.seek(5)
    assertEquals(8L, cursor.peek()?.range?.start?.byteOffset)
    assertEquals(1, cursor.remainingPage(1).size)
    assertEquals(8L, cursor.next()?.range?.start?.byteOffset)
    assertEquals(10L, cursor.next()?.range?.start?.byteOffset)
    assertNull(cursor.next())
    assertFalse(cursor.hasNext)
  }

  private fun identity(version: Long) = LanguageFileIdentity(
    documentId = DocumentId("document.delta"),
    documentVersion = DocumentVersion(version),
    languageId = "kotlin",
    frontendId = FrontendId("frontend.test"),
    frontendRevision = "frontend-1",
  )

  private fun element(id: String, start: Long, end: Long) = LanguageElement(
    id = ElementId(id),
    kind = ElementKindId("test.node"),
    category = ElementCategory.OTHER,
    range = range(start, end),
  )

  private fun token(start: Long, end: Long) = LanguageToken(
    kind = TokenKindId("test.token"),
    range = range(start, end),
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
