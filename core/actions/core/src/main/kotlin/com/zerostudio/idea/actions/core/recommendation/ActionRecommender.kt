package com.zerostudio.idea.actions.core.recommendation

import com.zerostudio.idea.actions.core.context.ActionContext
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
class ActionRecommendationRequest(
  val context: ActionContext,
  candidates: Collection<ActionDefinition>,
  val limit: Int = 5,
) {
  val candidates: List<ActionDefinition> =
    Collections.unmodifiableList(candidates.distinctBy { it.id }.take(MAX_CANDIDATES))
  init {
    require(limit in 1..MAX_RECOMMENDATIONS)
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
  private val timeoutMillis: Long = 250L,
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
      recommendations = merged,
      failures = failures.toList().sortedBy { it.recommenderId },
    )
  }
}
