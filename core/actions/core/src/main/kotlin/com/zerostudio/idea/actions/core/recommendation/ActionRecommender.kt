package com.zerostudio.idea.actions.core.recommendation

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionDocumentSnapshot
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.core.context.ActionSemanticContext
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** A bounded, immutable set of actions eligible for contextual recommendation. */
data class ActionRecommendationContext(
  val id: ActionContextId,
  val revision: ActionRevision,
  val projectId: String?,
  val editorSessionId: String?,
  val languageId: String?,
  val document: ActionDocumentSnapshot?,
  val selection: ActionSelectionSnapshot?,
  val semantic: ActionSemanticContext,
) {
  companion object {
    fun from(context: ActionContext) = ActionRecommendationContext(
      id = context.id,
      revision = context.revision,
      projectId = context.projectId,
      editorSessionId = context.editorSessionId,
      languageId = context.languageId,
      document = context.document,
      selection = context.selection,
      semantic = context.semantic,
    )
  }
}

/**
 * The request deliberately receives a redacted projection, not the original ActionContext.
 * Generic attributes, file URIs and arbitrary host values are excluded so an AI recommender
 * cannot accidentally receive source text or unrelated private host metadata.
 */
class ActionRecommendationRequest(
  context: ActionContext,
  candidates: Collection<ActionDefinition>,
  val limit: Int = 5,
  val treeRevision: Long? = null,
  val registryVersion: Long? = null,
) {
  val context: ActionRecommendationContext = ActionRecommendationContext.from(context)
  val candidates: List<ActionDefinition> =
    Collections.unmodifiableList(candidates.distinctBy { it.id }.take(MAX_CANDIDATES))
  init {
    require(limit in 1..MAX_RECOMMENDATIONS)
    require(treeRevision == null || treeRevision >= 0L)
    require(registryVersion == null || registryVersion >= 0L)
    require(candidates.size <= MAX_CANDIDATES) {
      "Recommendation candidates exceed the maximum of $MAX_CANDIDATES"
    }
  }
  companion object {
    const val MAX_CANDIDATES = 512
    const val MAX_RECOMMENDATIONS = 32
  }
}

/** One recommender's scored explanation for an existing action. */
data class ActionRecommendation(
  val actionId: ActionId,
  val score: Double,
  val reasonCode: String,
  val explanation: String,
  val recommenderId: String,
) {
  init {
    require(score.isFinite() && score in 0.0..1.0)
    require(reasonCode.isNotBlank() && reasonCode.length <= 128)
    require(explanation.isNotBlank() && explanation.length <= 512)
    require(recommenderId.isNotBlank() && recommenderId.length <= 128)
  }
}

/**
 * Recommenders may be deterministic rule engines or host-provided AI services.
 * Implementations must honor coroutine cancellation and must not execute returned actions.
 */
interface ActionRecommender {
  val id: String
  suspend fun recommend(request: ActionRecommendationRequest): List<ActionRecommendation>
}

data class ActionRecommendationSnapshot(
  val contextId: com.zerostudio.idea.actions.core.model.ActionContextId,
  val contextRevision: com.zerostudio.idea.actions.core.model.ActionRevision,
  val treeRevision: Long? = null,
  val registryVersion: Long? = null,
  recommendations: Collection<ActionRecommendation>,
  failures: Collection<ActionRecommendationFailure> = emptyList(),
) {
  val recommendations: List<ActionRecommendation> =
    Collections.unmodifiableList(recommendations.toList())
  val failures: List<ActionRecommendationFailure> =
    Collections.unmodifiableList(failures.toList())

  fun rankOf(actionId: ActionId): Int? =
    recommendations.indexOfFirst { it.actionId == actionId }.takeIf { it >= 0 }
}

data class ActionRecommendationFailure(
  val recommenderId: String,
  val message: String,
) {
  init {
    require(recommenderId.isNotBlank())
    require(message.isNotBlank())
  }
}

/**
 * Runs independent recommenders with bounded parallelism and per-recommender timeouts.
 * Invalid recommendations for actions outside the supplied candidate set are discarded.
 * Duplicate action scores are merged by maximum score; equal scores use stable action ID order.
 */
class ActionRecommendationResolver(
  private val maxConcurrentRecommenders: Int = 4,
  private val timeoutMillis: Long = 1_500L,
) {
  init {
    require(maxConcurrentRecommenders > 0)
    require(timeoutMillis > 0L)
  }

  suspend fun resolve(
    request: ActionRecommendationRequest,
    recommenders: Collection<ActionRecommender>,
  ): ActionRecommendationSnapshot = coroutineScope {
    val unique = recommenders.distinctBy { it.id }
    require(unique.size == recommenders.size) { "Recommender IDs must be unique" }
    val candidateIds = request.candidates.mapTo(HashSet()) { it.id }
    val semaphore = Semaphore(maxConcurrentRecommenders)
    val failures = java.util.concurrent.ConcurrentLinkedQueue<ActionRecommendationFailure>()
    val results = unique.map { recommender ->
      async {
        try {
          semaphore.withPermit {
            withTimeoutOrNull(timeoutMillis) {
              recommender.recommend(request).filter { it.actionId in candidateIds }
            } ?: run {
              failures += ActionRecommendationFailure(
                recommender.id,
                "Recommendation timed out after $timeoutMillis ms",
              )
              emptyList()
            }
          }
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          failures += ActionRecommendationFailure(
            recommender.id,
            failure.message?.takeIf(String::isNotBlank)
              ?: failure::class.java.simpleName.ifBlank { "Recommendation failed" },
          )
          emptyList()
        }
      }
    }.awaitAll().flatten()

    val merged = results.groupBy { it.actionId }.map { (actionId, values) ->
      values.maxWith(
        compareBy<ActionRecommendation> { it.score }
          .thenBy { it.recommenderId }
          .thenBy { it.reasonCode }
      ).copy(
        explanation = values.sortedByDescending { it.score }
          .first().explanation,
      )
    }.sortedWith(
      compareByDescending<ActionRecommendation> { it.score }
        .thenBy { it.actionId.value }
    ).take(request.limit)

    ActionRecommendationSnapshot(
      contextId = request.context.id,
      contextRevision = request.context.revision,
      treeRevision = request.treeRevision,
      registryVersion = request.registryVersion,
      recommendations = merged,
      failures = failures.toList().sortedBy { it.recommenderId },
    )
  }
}

/**
 * Deterministic local baseline for standard semantic slots.
 *
 * It matches stable Action IDs/keywords rather than localized titles. Product hosts can register
 * this alongside an AI-backed recommender; the resolver merges their scores. The class never
 * creates actions and only recommends definitions already present in the request.
 */
class SemanticActionRecommender(
  override val id: String = "core.semantic-keyword-rules",
) : ActionRecommender {
  init { require(id.isNotBlank()) }

  override suspend fun recommend(
    request: ActionRecommendationRequest,
  ): List<ActionRecommendation> = buildList {
    val slots = request.context.semantic
    val diagnostic = slots.slot<com.zerostudio.idea.actions.core.context.ActionSemanticSlot.DiagnosticError>(
      com.zerostudio.idea.actions.core.context.ActionSemanticSlotKey.DIAGNOSTIC_ERROR,
    )
    val ast = slots.slot<com.zerostudio.idea.actions.core.context.ActionSemanticSlot.AstNodeType>(
      com.zerostudio.idea.actions.core.context.ActionSemanticSlotKey.AST_NODE_TYPE,
    )
    val diff = slots.slot<com.zerostudio.idea.actions.core.context.ActionSemanticSlot.GitDiffHunk>(
      com.zerostudio.idea.actions.core.context.ActionSemanticSlotKey.GIT_DIFF_HUNK,
    )
    val selection = slots.slot<com.zerostudio.idea.actions.core.context.ActionSemanticSlot.SelectionRange>(
      com.zerostudio.idea.actions.core.context.ActionSemanticSlotKey.SELECTION_RANGE,
    )
    val hasSelection = selection?.let { it.endByteOffset > it.startByteOffset }
      ?: (request.context.selection?.isEmpty == false)

    request.candidates.forEach { definition ->
      val tokens = (definition.id.value + " " + definition.keywords.joinToString(" "))
        .lowercase()
        .replace('_', '-')
      val match = when {
        diagnostic != null && (tokens.contains("quick-fix") || tokens.contains("quickfix")) ->
          Triple(0.99, "diagnostic.quick-fix", "A compiler or language diagnostic is active")
        diagnostic != null && (tokens.contains("ai-fix") || tokens.contains("fix-diagnostic")) ->
          Triple(0.995, "diagnostic.ai-fix", "An AI diagnostic repair action is available")
        diagnostic != null && tokens.contains("explain-error") ->
          Triple(0.82, "diagnostic.explain", "Explain the active diagnostic")
        ast != null && tokens.contains("rename") ->
          Triple(0.90, "ast.rename", "A syntax node is available for symbol rename")
        ast != null && (tokens.contains("extract-variable") || tokens.contains("extract")) ->
          Triple(0.84, "ast.extract", "The current syntax node may support extraction")
        ast != null && tokens.contains("refactor") ->
          Triple(0.76, "ast.refactor", "A syntax-aware refactoring is relevant")
        diff != null && tokens.contains("stage-hunk") ->
          Triple(0.94, "git.stage-hunk", "A Git diff hunk is active")
        diff != null && tokens.contains("revert-hunk") ->
          Triple(0.91, "git.revert-hunk", "A Git diff hunk is active")
        diff != null && tokens.contains("explain-diff") ->
          Triple(0.78, "git.explain-diff", "Explain the current Git diff hunk")
        hasSelection && tokens.contains("comment") ->
          Triple(0.76, "selection.comment", "A code selection is active")
        selection != null && tokens.contains("format") ->
          Triple(0.73, "selection.format", "A code selection is active")
        selection != null && tokens.contains("copy") ->
          Triple(0.68, "selection.copy", "A text selection is active")
        selection != null && tokens.contains("cut") ->
          Triple(0.67, "selection.cut", "An editable text selection is active")
        selection != null && tokens.contains("paste") ->
          Triple(0.66, "selection.paste", "The editor selection context is active")
        else -> null
      }
      if (match != null) {
        add(
          ActionRecommendation(
            actionId = definition.id,
            score = match.first,
            reasonCode = match.second,
            explanation = match.third,
            recommenderId = id,
          )
        )
      }
    }
  }

