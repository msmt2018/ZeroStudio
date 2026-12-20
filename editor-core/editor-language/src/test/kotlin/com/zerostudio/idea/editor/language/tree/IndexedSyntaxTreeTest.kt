package com.zerostudio.idea.editor.language.tree

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class IndexedSyntaxTreeTest {
  private val root = SyntaxNodeId("root")
  private val block = SyntaxNodeId("block")
  private val name = SyntaxNodeId("name")
  private val leaf = SyntaxNodeId("leaf")
  private val fileType = LanguageElementTypeId("lang.file")
  private val blockType = LanguageElementTypeId("lang.block")
  private val tokenType = LanguageElementTypeId("lang.token")

  private fun tree() = IndexedSyntaxTree("lang", "r1", root, listOf(
    SyntaxNodeRecord(root, fileType, SyntaxByteRange(0, 20), null, listOf(block, leaf), 1),
    SyntaxNodeRecord(block, blockType, SyntaxByteRange(2, 12), root, listOf(name), 2),
    SyntaxNodeRecord(name, tokenType, SyntaxByteRange(4, 8), block, emptyList(), 3),
    SyntaxNodeRecord(leaf, tokenType, SyntaxByteRange(14, 18), root, emptyList(), 4),
  ))

  @Test fun lookupPagingAndSmallestContaining() {
    val tree = tree()
    assertEquals(4, tree.size)
    assertEquals(name, tree.smallestContaining(SyntaxByteRange(5, 7))?.id)
    assertEquals(block, tree.smallestContaining(SyntaxByteRange(3, 10))?.id)
    assertNull(tree.smallestContaining(SyntaxByteRange(21, 22)))
    assertEquals(listOf(block), tree.children(root, limit = 1).nodes.map { it.id })
    assertEquals(1, tree.children(root, limit = 1).nextOffset)
    assertEquals(listOf(leaf), tree.children(root, offset = 1, limit = 1).nodes.map { it.id })
  }

  @Test fun ancestorsAreNearestFirstAndBounded() {
    assertEquals(listOf(block), tree().ancestors(name, 1).map { it.id })
  }

  @Test fun rejectsMissingParentAndOutOfRangeChild() {
    assertThrows(IllegalArgumentException::class.java) {
      IndexedSyntaxTree("lang", "r1", root, listOf(
        SyntaxNodeRecord(root, fileType, SyntaxByteRange(0, 10), null, listOf(name), 1),
        SyntaxNodeRecord(name, tokenType, SyntaxByteRange(1, 2), block, emptyList(), 2),
      ))
    }
    assertThrows(IllegalArgumentException::class.java) {
      IndexedSyntaxTree("lang", "r1", root, listOf(
        SyntaxNodeRecord(root, fileType, SyntaxByteRange(0, 10), null, listOf(name), 1),
        SyntaxNodeRecord(name, tokenType, SyntaxByteRange(11, 12), root, emptyList(), 2),
      ))
    }
  }

  @Test fun closeInvalidatesAccess() {
    val tree = tree()
    tree.close()
    assertThrows(IllegalStateException::class.java) { tree.find(root) }
  }

  @Test fun lazyNodeParsesOnceAndPublishesImmutableChildren() {
    val calls = AtomicInteger()
    val node = SingleFlightLazyCompositeNode(blockType) {
      calls.incrementAndGet()
      listOf("a", "b")
    }
    assertEquals(LazyParseState.UNPARSED, node.state)
    assertEquals(listOf("a", "b"), node.materializeChildren())
    assertEquals(LazyParseState.PARSED, node.state)
    assertEquals(1, calls.get())
    assertThrows(UnsupportedOperationException::class.java) {
      (node.materializeChildren() as MutableList).add("c")
    }
  }

  @Test fun concurrentCallersShareOneParse() {
    val calls = AtomicInteger()
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val node = SingleFlightLazyCompositeNode(blockType) {
      calls.incrementAndGet()
      entered.countDown()
      check(release.await(2, TimeUnit.SECONDS))
      listOf("child")
    }
    val executor = Executors.newFixedThreadPool(2)
    try {
      val first = executor.submit<List<String>> { node.materializeChildren() }
      assertTrue(entered.await(2, TimeUnit.SECONDS))
      val second = executor.submit<List<String>> { node.materializeChildren() }
      release.countDown()
      assertEquals(listOf("child"), first.get(2, TimeUnit.SECONDS))
      assertEquals(listOf("child"), second.get(2, TimeUnit.SECONDS))
      assertEquals(1, calls.get())
    } finally {
      release.countDown()
      executor.shutdownNow()
    }
  }

  @Test fun failedLazyParseIsNotRetried() {
    val calls = AtomicInteger()
    val error = IllegalArgumentException("broken")
    val node = SingleFlightLazyCompositeNode(blockType) {
      calls.incrementAndGet()
      throw error
    }
    assertSame(error, assertThrows(IllegalArgumentException::class.java) { node.materializeChildren() })
    assertThrows(LazyParseFailureException::class.java) { node.materializeChildren() }
    assertEquals(1, calls.get())
    assertEquals(LazyParseState.FAILED, node.state)
  }

  @Test fun conservativeReparsePolicy() {
    val policy = ConservativeIncrementalReparsePolicy()
    val base = ReparseRequest(fileType, fileType, 0, 10, 0, 10, 4, 4)
    assertEquals(ReparseDecision.ReuseUnchanged, policy.decide(base))
    assertEquals(ReparseDecision.RebuildSubtree, policy.decide(base.copy(newType = blockType)))
    assertEquals(ReparseDecision.ReparseInPlace, policy.decide(base.copy(newTextHash = 5)))
    assertEquals(ReparseDecision.ReparseInPlace, policy.decide(base.copy(newRangeEnd = 11)))
  }

  @Test fun builderValidatesElementTypesAndBuildsParentChildLinks() {
    val registry = LanguageElementTypeRegistry.builder("lang")
      .register(FileElementType(fileType, "lang", "FILE"))
      .register(CompositeElementType(blockType, "lang", "BLOCK"))
      .register(LeafElementType(tokenType, "lang", "TOKEN"))
      .build()
    val built = SyntaxTreeBuilder("lang", "r2", registry, root)
      .addNode(root, fileType, SyntaxByteRange(0, 20), null, 1)
      .addNode(block, blockType, SyntaxByteRange(2, 12), root, 2)
      .addNode(name, tokenType, SyntaxByteRange(4, 8), block, 3)
      .addNode(leaf, tokenType, SyntaxByteRange(14, 18), root, 4)
      .build()
    assertEquals(listOf(block, leaf), built.require(root).childIds)
    assertEquals(listOf(name), built.require(block).childIds)
  }

  @Test fun builderRejectsUnknownTypeAndDoesNotPartiallyInsertNode() {
    val registry = LanguageElementTypeRegistry.builder("lang")
      .register(FileElementType(fileType, "lang", "FILE"))
      .register(LeafElementType(tokenType, "lang", "TOKEN"))
      .build()
    val builder = SyntaxTreeBuilder("lang", "r2", registry, root)
      .addNode(root, fileType, SyntaxByteRange(0, 10), null, 1)
    assertThrows(IllegalArgumentException::class.java) {
      builder.addNode(name, LanguageElementTypeId("missing"), SyntaxByteRange(1, 2), root, 2)
    }
    assertThrows(IllegalArgumentException::class.java) {
      builder.addNode(name, tokenType, SyntaxByteRange(1, 2), SyntaxNodeId("missing-parent"), 2)
    }
    val tree = builder.addNode(name, tokenType, SyntaxByteRange(1, 2), root, 2).build()
    assertEquals(listOf(name), tree.require(root).childIds)
  }

  @Test fun subtreeReplacementProducesNewTreeAndPreservesOriginal() {
    val original = tree()
    val replacementRoot = SyntaxNodeId("replacement")
    val replacementLeaf = SyntaxNodeId("replacement-leaf")
    val updated = original.replaceSubtree(
      oldSubtreeRoot = block,
      replacementRootId = replacementRoot,
      replacementRecords = listOf(
        SyntaxNodeRecord(replacementRoot, blockType, SyntaxByteRange(2, 12), root,
          listOf(replacementLeaf), 20),
        SyntaxNodeRecord(replacementLeaf, tokenType, SyntaxByteRange(5, 9),
          replacementRoot, emptyList(), 21),
      ),
    )
    assertEquals(listOf(replacementRoot, leaf), updated.require(root).childIds)
    assertEquals(replacementLeaf, updated.smallestContaining(SyntaxByteRange(6, 7))?.id)
    assertEquals(listOf(block, leaf), original.require(root).childIds)
    assertNull(updated.find(name))
  }

}
