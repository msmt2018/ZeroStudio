package com.zerostudio.idea.editor.language.tree

import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.LanguageParser
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.ParserRequest
import com.zerostudio.idea.editor.language.api.TokenKindId
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap

enum class ParserDiagnosticSeverity { INFO, WARNING, ERROR, FATAL }

data class ParserDiagnostic(
  val code: String,
  val message: String,
  val severity: ParserDiagnosticSeverity,
  val range: TextRange,
  val recoveryAction: ParserRecoveryAction,
  val synchronizationPoint: ParserRecoverySynchronizationPoint? = null,
) {
  init {
    require(code.isNotBlank())
    require(message.isNotBlank())
  }
}

enum class ParserRecoveryAction { NONE, INSERT_SYNTHETIC, DELETE_UNEXPECTED, SKIP_TO_SYNC, ABORT_REGION }

data class ParserRecoverySynchronizationPoint(
  val byteOffset: Long,
  val tokenKind: TokenKindId?,
  val reason: String,
) {
  init { require(byteOffset >= 0L); require(reason.isNotBlank()) }
}

data class ParserRecoveryResult(
  val snapshot: LanguageStructureSnapshot,
  diagnostics: List<ParserDiagnostic>,
  synchronizationPoints: List<ParserRecoverySynchronizationPoint>,
  val recovered: Boolean,
) {
  val diagnostics: List<ParserDiagnostic> = Collections.unmodifiableList(diagnostics.toList())
  val synchronizationPoints: List<ParserRecoverySynchronizationPoint> =
    Collections.unmodifiableList(synchronizationPoints.toList())
  init {
    require(this.synchronizationPoints.zipWithNext().all { (a, b) -> a.byteOffset <= b.byteOffset })
    require(this.diagnostics.all { diagnostic ->
      diagnostic.synchronizationPoint == null || diagnostic.synchronizationPoint in this.synchronizationPoints
    })
  }
}

/** Optional extension; existing LanguageParser implementations remain source-compatible. */
interface RecoveringLanguageParser : LanguageParser {
  suspend fun parseWithRecovery(request: ParserRequest): ParserRecoveryResult
}

data class ParserRecoveryToken(
  val kind: TokenKindId,
  val range: SyntaxByteRange,
)

data class ParserRecoveryInput(
  val tokens: List<ParserRecoveryToken>,
  val startTokenIndex: Int,
  val synchronizationKinds: Set<TokenKindId>,
  val maxSkippedTokens: Int = 10_000,
) {
  init {
    require(startTokenIndex in 0..tokens.size)
    require(maxSkippedTokens > 0)
    require(tokens.zipWithNext().all { (a, b) -> a.range.endExclusive <= b.range.start })
  }
}

data class ParserRecoveryDecision(
  val action: ParserRecoveryAction,
  val resumeTokenIndex: Int,
  val synchronizationPoint: ParserRecoverySynchronizationPoint?,
  val skippedTokenCount: Int,
) {
  init {
    require(resumeTokenIndex >= 0)
    require(skippedTokenCount >= 0)
    require((action == ParserRecoveryAction.SKIP_TO_SYNC) == (synchronizationPoint != null))
  }
}

fun interface ParserErrorRecoveryStrategy {
  fun recover(input: ParserRecoveryInput): ParserRecoveryDecision
}

/** Panic-mode recovery that stops before, rather than consuming, a synchronization token. */
class PanicModeParserErrorRecoveryStrategy : ParserErrorRecoveryStrategy {
  override fun recover(input: ParserRecoveryInput): ParserRecoveryDecision {
    var index = input.startTokenIndex
    var skipped = 0
    while (index < input.tokens.size && skipped < input.maxSkippedTokens) {
      val token = input.tokens[index]
      if (token.kind in input.synchronizationKinds) {
        val point = ParserRecoverySynchronizationPoint(
          byteOffset = token.range.start,
          tokenKind = token.kind,
          reason = "Reached configured parser synchronization token",
        )
        return ParserRecoveryDecision(ParserRecoveryAction.SKIP_TO_SYNC, index, point, skipped)
      }
      index++
      skipped++
    }
    return ParserRecoveryDecision(
      action = ParserRecoveryAction.ABORT_REGION,
      resumeTokenIndex = index,
      synchronizationPoint = null,
      skippedTokenCount = skipped,
    )
  }
}

/** Stable content hash; zero is reserved to mean that no hash has been computed. */
object SyntaxContentHash {
  fun hash(source: ByteArray, start: Int = 0, endExclusive: Int = source.size): Long {
    require(start >= 0 && endExclusive >= start && endExclusive <= source.size)
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(source, start, endExclusive - start)
    val bytes = digest.digest()
    var value = 0L
    for (index in 0 until Long.SIZE_BYTES) {
      value = (value shl 8) or (bytes[index].toLong() and 0xffL)
    }
    return if (value == 0L) Long.MIN_VALUE else value
  }
}

data class SyntaxTreeReuseResult(
  val tree: IndexedSyntaxTree,
  val reusedNodeIds: Map<SyntaxNodeId, SyntaxNodeId>,
)

/** Reuses IDs only when parent context and non-zero content hashes match exactly. */
object SyntaxTreeRevisionReuser {
  fun reuse(previous: IndexedSyntaxTree, candidate: IndexedSyntaxTree): SyntaxTreeReuseResult {
    require(previous.languageId == candidate.languageId)
    require(previous.revision != candidate.revision) { "Node ID reuse requires a new tree revision" }
    val mapping = LinkedHashMap<SyntaxNodeId, SyntaxNodeId>()
    val previousRoot = previous.require(previous.rootId)
    val candidateRoot = candidate.require(candidate.rootId)
    require(previousRoot.typeId == candidateRoot.typeId)
    mapping[candidateRoot.id] = previousRoot.id
    val pending = java.util.ArrayDeque<Pair<SyntaxNodeId, SyntaxNodeId>>()
    pending.addLast(candidateRoot.id to previousRoot.id)
    while (pending.isNotEmpty()) {
      val (newParentId, oldParentId) = pending.removeFirst()
      val newParent = candidate.require(newParentId)
      val oldParent = previous.require(oldParentId)
      val oldByKey = LinkedHashMap<ReuseKey, java.util.ArrayDeque<SyntaxNodeId>>()
      oldParent.childIds.forEach { oldId ->
        val old = previous.require(oldId)
        val key = ReuseKey(old.typeId, old.textHash, old.range.length, old.childIds.size)
        if (old.textHash != 0L) oldByKey.getOrPut(key) { java.util.ArrayDeque() }.addLast(oldId)
      }
      newParent.childIds.forEach { newId ->
        val fresh = candidate.require(newId)
        if (fresh.textHash != 0L) {
          val key = ReuseKey(fresh.typeId, fresh.textHash, fresh.range.length, fresh.childIds.size)
          val oldId = oldByKey[key]?.pollFirst()
          if (oldId != null) {
            mapping[newId] = oldId
            pending.addLast(newId to oldId)
          }
        }
      }
    }
    val remapped = candidate.allNodes().map { node ->
      val id = mapping[node.id] ?: node.id
      val parentId = node.parentId?.let { mapping[it] ?: it }
      val childIds = node.childIds.map { mapping[it] ?: it }
      SyntaxNodeRecord(id, node.typeId, node.range, parentId, childIds, node.textHash)
    }
    val tree = IndexedSyntaxTree(candidate.languageId, candidate.revision, mapping[candidate.rootId] ?: candidate.rootId, remapped)
    return SyntaxTreeReuseResult(tree, Collections.unmodifiableMap(mapping))
  }

  private data class ReuseKey(
    val typeId: LanguageElementTypeId,
    val textHash: Long,
    val rangeLength: Long,
    val childCount: Int,
  )
}