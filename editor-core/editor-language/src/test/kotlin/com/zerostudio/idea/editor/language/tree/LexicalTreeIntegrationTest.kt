package com.zerostudio.idea.editor.language.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LexicalTreeIntegrationTest {
  private val root = SyntaxNodeId("root")
  private val block = SyntaxNodeId("block")
  private val token = SyntaxNodeId("token")
  private val fileType = LanguageElementTypeId("lang.file")
  private val blockType = LanguageElementTypeId("lang.block")
  private val tokenType = LanguageElementTypeId("lang.identifier")

  private fun registry() = LanguageElementTypeRegistry.builder("lang")
    .register(FileElementType(fileType, "lang", "FILE"))
    .register(CompositeElementType(blockType, "lang", "BLOCK"))
    .register(LeafElementType(tokenType, "lang", "IDENTIFIER"))
    .build()

  private fun tree() = IndexedSyntaxTree(
    languageId = "lang",
    revision = "r1",
    rootId = root,
    records = listOf(
      SyntaxNodeRecord(root, fileType, SyntaxByteRange(0, 30), null, listOf(block), 1L),
      SyntaxNodeRecord(block, blockType, SyntaxByteRange(2, 20), root, listOf(token), 2L),
      SyntaxNodeRecord(token, tokenType, SyntaxByteRange(4, 8), block, emptyList(), 3L),
    ),
    typeRegistry = registry(),
  )

  @Test fun tokenSetQueryReturnsMatchingNodesInPreOrder() {
    val registry = registry()
    val tree = tree()
    val matches = tree.findByTokenSet(
      tokenSet = LanguageTokenSet.of(tokenType),
      typeRegistry = registry,
    )
    assertEquals(listOf(token), matches.map { it.id })
  }

  @Test fun parentAwareTokenSetChecksActualParentType() {
    val registry = registry()
    val tree = tree()
    val accepted = ParentAwareLanguageTokenSet(
      languageId = "lang",
      tokens = LanguageTokenSet.of(tokenType),
      allowedParentTypes = LanguageTokenSet.of(blockType),
    )
    val rejected = ParentAwareLanguageTokenSet(
      languageId = "lang",
      tokens = LanguageTokenSet.of(tokenType),
      allowedParentTypes = LanguageTokenSet.of(fileType),
    )
    assertEquals(listOf(token), tree.findByTokenSet(
      tokenSet = LanguageTokenSet.of(tokenType),
      typeRegistry = registry,
      parentAware = accepted,
    ).map { it.id })
    assertTrue(tree.findByTokenSet(
      tokenSet = LanguageTokenSet.of(tokenType),
      typeRegistry = registry,
      parentAware = rejected,
    ).isEmpty())
  }

  @Test fun tokenSetQueryRespectsRangeAndResultLimit() {
    val tree = tree()
    assertTrue(tree.findByTokenSet(
      tokenSet = LanguageTokenSet.of(tokenType),
      typeRegistry = registry(),
      range = SyntaxByteRange(10, 12),
    ).isEmpty())
    assertEquals(1, tree.findByTokenSet(
      tokenSet = LanguageTokenSet.of(tokenType),
      typeRegistry = registry(),
      maxResults = 1,
    ).size)
  }
}
