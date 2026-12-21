package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PsiInjectedOffsetMapTest {
  @Test
  fun prefixAndSuffixAreNotMappedToHost() {
    val place = PsiInjectionPlace(TextRange(TextOffset(10), TextOffset(16)), "pre", "post")
    val escaper = IdentityEscaper()
    val map = PsiInjectedOffsetMap.create(place, "abcdef", "abcdef", escaper)

    assertNull(map.injectedToHost(0))
    assertNull(map.injectedToHost(2))
    assertEquals(10L, map.injectedToHost(3))
    assertEquals(16L, map.injectedToHost(9))
    assertNull(map.injectedToHost(10))
    assertNull(map.injectedToHost(map.injectedTextLength))
  }

  @Test
  fun utf8MultibyteHostOffsetsRemainByteBased() {
    val host = "a你b"
    val place = PsiInjectionPlace(TextRange(TextOffset(20), TextOffset(25)))
    val escaper = IdentityEscaper()
    val map = PsiInjectedOffsetMap.create(place, host, host, escaper)

    assertEquals(20L, map.injectedToHost(0))
    assertEquals(21L, map.injectedToHost(1))
    assertEquals(24L, map.injectedToHost(2))
    assertEquals(25L, map.injectedToHost(3))
  }

  @Test
  fun surrogatePairInteriorBoundaryIsRejected() {
    val host = "a😀b"
    val place = PsiInjectionPlace(TextRange(TextOffset(0), TextOffset(6)))
    val map = PsiInjectedOffsetMap.create(place, host, host, IdentityEscaper())

    assertNull(map.injectedToHost(2))
    assertEquals(1L, map.injectedToHost(1))
    assertEquals(5L, map.injectedToHost(3))
  }

  @Test
  fun duplicateReverseOffsetsFailClosed() {
    val place = PsiInjectionPlace(TextRange(TextOffset(0), TextOffset(2)))
    val escaper = object : PsiLiteralTextEscaper {
      override fun decode(hostText: CharSequence): CharSequence = "x"

      override fun getOffsetInHost(
        decodedOffset: Int,
        hostText: CharSequence,
        decodedText: CharSequence,
      ): Long? = 0L
    }
    val map = PsiInjectedOffsetMap.create(place, "ab", "xx", escaper)

    assertNull(map.hostToInjected(0L))
  }


  @Test
  fun escapedCharactersMapAcrossDifferentHostAndInjectedLengths() {
    val host = "a\\nb"
    val decoded = "a\nb"
    val place = PsiInjectionPlace(TextRange(TextOffset(40), TextOffset(44)))
    val escaper = object : PsiLiteralTextEscaper {
      override fun decode(hostText: CharSequence): CharSequence = decoded

      override fun getOffsetInHost(
        decodedOffset: Int,
        hostText: CharSequence,
        decodedText: CharSequence,
      ): Long? = when (decodedOffset) {
        0 -> 0L
        1 -> 1L
        2 -> 3L
        3 -> 4L
        else -> null
      }
    }
    val map = PsiInjectedOffsetMap.create(place, host, decoded, escaper)

    assertEquals(40L, map.injectedToHost(0))
    assertEquals(41L, map.injectedToHost(1))
    assertEquals(43L, map.injectedToHost(2))
    assertEquals(44L, map.injectedToHost(3))
    assertEquals(2, map.hostToInjected(43L))
    assertNull(map.hostToInjected(42L))
  }

  @Test
  fun nestedInjectionRejectsCyclesAndDepthOverflow() {
    val identity = LanguageFileIdentity(
      documentId = DocumentId("doc"),
      documentVersion = DocumentVersion(7L),
      languageId = "host",
      frontendId = FrontendId("frontend"),
      frontendRevision = "1",
    )
    val descriptor = PsiInjectedFileDescriptor(
      hostElementId = ElementId("host-element"),
      languageId = "sql",
      hostRange = TextRange(TextOffset(1), TextOffset(4)),
      prefix = "",
      suffix = "",
      decodedText = "abc",
    )
    val root = PsiInjectionAncestry.root(maxDepth = 2)
    val nested = root.descend(descriptor, identity)

    assertEquals(1, nested.depth)
    org.junit.Assert.assertThrows(IllegalStateException::class.java) {
      nested.descend(descriptor, identity)
    }
    val distinctDescriptor = descriptor.copy(
      hostElementId = ElementId("nested-host"),
      hostRange = TextRange(TextOffset(2), TextOffset(5)),
    )
    val deepest = nested.descend(distinctDescriptor, identity)
    assertEquals(2, deepest.depth)
    org.junit.Assert.assertThrows(IllegalStateException::class.java) {
      deepest.descend(distinctDescriptor.copy(hostElementId = ElementId("third-host")), identity)
    }
  }

  private class IdentityEscaper : PsiLiteralTextEscaper {
    override fun decode(hostText: CharSequence): CharSequence = hostText

    override fun getOffsetInHost(
      decodedOffset: Int,
      hostText: CharSequence,
      decodedText: CharSequence,
    ): Long? = hostText.subSequence(0, decodedOffset).toString()
      .toByteArray(Charsets.UTF_8).size.toLong()
  }
}
