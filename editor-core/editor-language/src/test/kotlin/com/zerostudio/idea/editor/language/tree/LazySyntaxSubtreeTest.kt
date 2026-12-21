package com.zerostudio.idea.editor.language.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class LazySyntaxSubtreeTest {
  private val root = SyntaxNodeId("root")
  private val oldBlock = SyntaxNodeId("old-block")
  private val fileType = LanguageElementTypeId("lang.file")
  private val blockType = LanguageElementTypeId("lang.block")
  private val leafType = LanguageElementTypeId("lang.leaf")

  private fun tree(): IndexedSyntaxTree {
    val registry = LanguageElementTypeRegistry.builder("lang")
      .register(FileElementType(fileType, "lang", "FILE"))
      .register(CompositeElementType(blockType, "lang", "BLOCK", supportsLazyParsing = true))
      .register(LeafElementType(leafType, "lang", "LEAF"))
      .build()
    return IndexedSyntaxTree(
      languageId = "lang",
      revision = "r1",
      rootId = root,
      records = listOf(
        SyntaxNodeRecord(root, fileType, SyntaxByteRange(0, 20), null, listOf(oldBlock), 1L),
        SyntaxNodeRecord(oldBlock, blockType, SyntaxByteRange(2, 18), root, emptyList(), 2L),
      ),
      typeRegistry = registry,
    )
  }

  @Test fun materializesOnceAndPublishesValidatedReplacementTree() {
    val calls = AtomicInteger()
    val replacementRoot = SyntaxNodeId("new-block")
    val replacementLeaf = SyntaxNodeId("new-leaf")
    val lazy = SingleFlightLazySyntaxSubtree(blockType, replacementRoot) {
      calls.incrementAndGet()
      listOf(
        SyntaxNodeRecord(
          replacementRoot, blockType, SyntaxByteRange(2, 18), root,
          listOf(replacementLeaf), 3L,
        ),
        SyntaxNodeRecord(
          replacementLeaf, leafType, SyntaxByteRange(4, 8), replacementRoot,
          emptyList(), 4L,
        ),
      )
    }
    val original = tree()
    val updated = lazy.materializeInto(original, oldBlock)
    assertEquals(LazyParseState.PARSED, lazy.state)
    assertEquals(1, calls.get())
    assertEquals(listOf(replacementRoot), updated.require(root).childIds)
    assertEquals(replacementLeaf, updated.smallestContaining(SyntaxByteRange(5, 7))?.id)
    assertEquals(oldBlock, original.require(root).childIds.single())
    assertNotSame(original, updated)
    lazy.materialize()
    assertEquals(1, calls.get())
  }


  @Test fun cancellationDoesNotPoisonLazySubtreeState() {
    val attempts = AtomicInteger()
    val replacementRoot = SyntaxNodeId("new-block")
    val lazy = SingleFlightLazySyntaxSubtree(blockType, replacementRoot) {
      if (attempts.incrementAndGet() == 1) {
        throw kotlinx.coroutines.CancellationException("cancelled")
      }
      listOf(
        SyntaxNodeRecord(
          replacementRoot, blockType, SyntaxByteRange(2, 18), root, emptyList(), 3L,
        ),
      )
    }

    assertThrows(kotlinx.coroutines.CancellationException::class.java) {
      lazy.materialize()
    }

    assertEquals(LazyParseState.UNPARSED, lazy.state)
    assertEquals(replacementRoot, lazy.materialize().single().id)
    assertEquals(2, attempts.get())
    assertEquals(LazyParseState.PARSED, lazy.state)
  }

  @Test fun failedLazyParseIsStableAndNotRetried() {
    val calls = AtomicInteger()
    val lazy = SingleFlightLazySyntaxSubtree(blockType, SyntaxNodeId("new-block")) {
      calls.incrementAndGet()
      throw IllegalArgumentException("invalid parse")
    }
    assertThrows(IllegalArgumentException::class.java) { lazy.materialize() }
    assertThrows(LazySyntaxSubtreeFailureException::class.java) { lazy.materialize() }
    assertEquals(1, calls.get())
    assertEquals(LazyParseState.FAILED, lazy.state)
  }
}
