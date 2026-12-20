package com.zerostudio.idea.editor.language.tree

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.lexing.LexicalToken
import com.zerostudio.idea.editor.language.lexing.LexingCompleteness
import com.zerostudio.idea.editor.language.lexing.LexingRequest
import com.zerostudio.idea.editor.language.lexing.LexingResult
import com.zerostudio.idea.editor.language.lexing.validateAgainst
import java.util.ArrayDeque
import java.util.Collections

/**
 * Converts one complete, revision-validated lexical result into immutable leaf records below an
 * existing file/composite node. Partial lexical pages are rejected because publishing them as a
 * complete child list would make the tree snapshot lie about completeness.
 */
object LexicalTreeIntegration {
  fun appendLeafBatch(
    tree: IndexedSyntaxTree,
    parentId: SyntaxNodeId,
    request: LexingRequest,
    result: LexingResult,
    expectedIdentity: LanguageFileIdentity,
    expectedProviderId: String,
    expectedProviderRevision: String,
    typeRegistry: LanguageElementTypeRegistry,
    typeIdFor: (LexicalToken) -> LanguageElementTypeId,
    nodeIdFor: (LexicalToken, Int) -> SyntaxNodeId,
    textHashFor: (LexicalToken) -> Long = { 0L },
    maxTokens: Int = 100_000,
  ): IndexedSyntaxTree {
    require(maxTokens > 0)
    require(typeRegistry.languageId == tree.languageId)
    require(tree.languageId == expectedIdentity.languageId)
    require(tree.revision == expectedIdentity.frontendRevision)
    require(request.snapshot.documentId == expectedIdentity.documentId)
    require(request.snapshot.version == expectedIdentity.documentVersion)
    result.validateAgainst(request, expectedProviderId, expectedProviderRevision)
    require(result.completeness == LexingCompleteness.COMPLETE && result.nextOffset == null) {
      "A partial or truncated lexical result cannot be published as a complete Tree child list"
    }
    require(result.tokens.size <= maxTokens) {
      "Lexical batch exceeds the Tree leaf-node budget"
    }

    val parent = tree.require(parentId)
    val parentType = typeRegistry.require(parent.typeId)
    require(parentType.shape == LanguageElementShape.FILE ||
      parentType.shape == LanguageElementShape.COMPOSITE ||
      parentType.shape == LanguageElementShape.LAZY_COMPOSITE ||
      parentType.shape == LanguageElementShape.REPARSEABLE_COMPOSITE
    ) { "Lexical leaves require a file or composite parent" }
    require(parent.childIds.isEmpty()) {
      "Lexical leaves can only be appended to an empty composite node"
    }

    val records = ArrayList<SyntaxNodeRecord>(tree.size + result.tokens.size)
    val pending = ArrayDeque<SyntaxNodeId>()
    pending.addLast(tree.rootId)
    while (pending.isNotEmpty()) {
      val id = pending.removeFirst()
      val node = tree.require(id)
      records += node
      node.childIds.forEach(pending::addLast)
    }

    val leafIds = HashSet<SyntaxNodeId>(result.tokens.size)
    var previousEnd = parent.range.start
    result.tokens.forEachIndexed { index, token ->
      val start = token.range.start.byteOffset
      val end = token.range.end.byteOffset
      require(start >= previousEnd) { "Lexical tokens are not ordered and non-overlapping" }
      require(start >= parent.range.start && end <= parent.range.endExclusive) {
        "Lexical token is outside its target parent range"
      }
      val typeId = typeIdFor(token)
      val type = typeRegistry.require(typeId)
      require(type.shape == LanguageElementShape.LEAF ||
        type.shape == LanguageElementShape.REPARSEABLE_LEAF
      ) { "Lexical token type must be a leaf element type" }
      val id = nodeIdFor(token, index)
      require(leafIds.add(id)) { "Duplicate lexical leaf node ID: ${id.value}" }
      require(tree.find(id) == null) { "Lexical leaf ID collides with an existing syntax node" }
      records += SyntaxNodeRecord(
        id = id,
        typeId = typeId,
        range = SyntaxByteRange(start, end),
        parentId = parentId,
        childIds = emptyList(),
        textHash = textHashFor(token),
      )
      previousEnd = end
    }

    val updatedParent = SyntaxNodeRecord(
      id = parent.id,
      typeId = parent.typeId,
      range = parent.range,
      parentId = parent.parentId,
      childIds = leafIds.toList(),
      textHash = parent.textHash,
    )
    val updatedRecords = records.map { if (it.id == parentId) updatedParent else it }
    return IndexedSyntaxTree(
      languageId = tree.languageId,
      revision = tree.revision,
      rootId = tree.rootId,
      records = updatedRecords,
      typeRegistry = typeRegistry,
    )
  }
}

/**
 * Bounded TokenSet-style query over the immutable indexed syntax tree.
 *
 * Parent-aware matching is evaluated against the actual parent element type. Results are
 * returned in deterministic pre-order and are capped by [maxResults].
 */
fun IndexedSyntaxTree.findByTokenSet(
  tokenSet: LanguageTokenSet,
  typeRegistry: LanguageElementTypeRegistry,
  parentAware: ParentAwareLanguageTokenSet? = null,
  range: SyntaxByteRange? = null,
  maxResults: Int = 10_000,
): List<SyntaxNodeRecord> {
  require(maxResults > 0)
  require(typeRegistry.languageId == languageId)
  val matches = ArrayList<SyntaxNodeRecord>(minOf(maxResults, 256))
  val pending = ArrayDeque<SyntaxNodeId>()
  pending.addLast(rootId)
  while (pending.isNotEmpty() && matches.size < maxResults) {
    val node = require(pending.removeLast())
    val type = typeRegistry.require(node.typeId)
    val parentType = node.parentId?.let { typeRegistry.require(require(it).typeId) }
    val inRange = range == null || node.range.start < range.endExclusive &&
      node.range.endExclusive > range.start
    val accepted = if (parentAware == null) {
      type in tokenSet
    } else {
      parentAware.accepts(type, parentType)
    }
    if (accepted && inRange) matches += node
    for (index in node.childIds.indices.reversed()) {
      pending.addLast(node.childIds[index])
    }
  }
  return Collections.unmodifiableList(matches)
}
