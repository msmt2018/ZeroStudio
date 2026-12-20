package com.zerostudio.idea.editor.language.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageElementTypesTest {
  private val file = FileElementType(LanguageElementTypeId("test.file"), "test", "TEST_FILE")
  private val identifier = LeafElementType(LanguageElementTypeId("test.identifier"), "test", "IDENTIFIER")
  private val whitespace = LeafElementType(
    LanguageElementTypeId("test.whitespace"), "test", "WHITESPACE", isWhitespace = true,
  )
  private val block = CompositeElementType(
    LanguageElementTypeId("test.block"), "test", "BLOCK", supportsLazyParsing = true,
  )
  private val errorBlock = CompositeElementType(
    LanguageElementTypeId("test.error.block"), "test", "ERROR_BLOCK", isError = true,
  )

  @Test fun registryRequiresExactlyOneFileRootAndRejectsDuplicateIds() {
    assertThrows(IllegalArgumentException::class.java) {
      LanguageElementTypeRegistry.builder("test").register(identifier).build()
    }
    assertThrows(IllegalArgumentException::class.java) {
      LanguageElementTypeRegistry.builder("test").register(file).register(identifier).register(identifier)
    }
    val registry = LanguageElementTypeRegistry.builder("test")
      .register(file).register(identifier).register(block).build()
    assertEquals(3, registry.size)
    assertEquals(identifier, registry.require(identifier.id))
    assertNull(registry.find(LanguageElementTypeId("test.missing")))
  }

  @Test fun registryRejectsTypesFromAnotherLanguage() {
    val foreign = LeafElementType(LanguageElementTypeId("other.identifier"), "other", "IDENTIFIER")
    assertThrows(IllegalArgumentException::class.java) {
      LanguageElementTypeRegistry.builder("test").register(foreign)
    }
  }

  @Test fun tokenSetSupportsSetOperationsWithoutMutation() {
    val first = LanguageTokenSet.of(identifier.id, whitespace.id)
    val second = LanguageTokenSet.of(whitespace.id, block.id)
    assertEquals(setOf(whitespace.id), first.intersect(second).toSet())
    assertEquals(setOf(identifier.id), first.subtract(second).toSet())
    assertEquals(setOf(identifier.id, whitespace.id, block.id), first.union(second).toSet())
    assertTrue(identifier in first)
    assertFalse(block in first)
  }

  @Test fun parentAwareSetChecksLanguageAndParentType() {
    val accepted = ParentAwareLanguageTokenSet(
      "test", LanguageTokenSet.of(identifier.id), LanguageTokenSet.of(block.id),
    )
    assertTrue(accepted.accepts(identifier, block))
    assertFalse(accepted.accepts(identifier, file))
    val foreignParent = CompositeElementType(
      LanguageElementTypeId("foreign.block"), "foreign", "BLOCK",
    )
    assertFalse(accepted.accepts(identifier, foreignParent))
  }

  @Test fun reparseRequestReportsRangeLengthChanges() {
    val request = ReparseRequest(identifier.id, identifier.id, 4, 8, 5, 9, 1, 2)
    assertFalse(request.rangeLengthChanged)
    assertTrue(request.copy(newRangeEnd = 10).rangeLengthChanged)
  }

  @Test fun compositeElementTypeCanRepresentParserErrorNodes() {
    assertTrue(errorBlock.isError)
    assertEquals(LanguageElementShape.COMPOSITE, errorBlock.shape)
  }

  @Test fun typeMetadataExposesLazyAndReparseShapes() {
    assertEquals(LanguageElementShape.LAZY_COMPOSITE, block.shape)
    assertEquals(LanguageElementShape.LEAF, identifier.shape)
    assertEquals(LanguageElementShape.FILE, file.shape)
  }
}
