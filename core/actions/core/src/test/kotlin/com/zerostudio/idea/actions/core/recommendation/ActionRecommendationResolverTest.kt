package com.zerostudio.idea.actions.core.recommendation

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionSemanticContext
import com.zerostudio.idea.actions.core.context.ActionSemanticSlot
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRecommendationResolverTest {
  @Test
  fun mergesRecommendationsByBestScoreAndDropsUnknownActionIds() = runBlocking {
    val context = context()
    val fix = definition("editor.ai-fix")
    val quickFix = definition("editor.quick-fix")
    val unknown = ActionId("editor.not-in-tree")
    val recommenders = listOf(
      recommender("rules") {
        listOf(
          recommendation(fix.id, 0.8, "diagnostic.fix", "Fix the diagnostic", "rules"),
          recommendation(quickFix.id, 0.7, "diagnostic.quickfix", "Show quick fixes", "rules"),
          recommendation(unknown, 1.0, "unknown", "Not a candidate", "rules"),
        )
      },
      recommender("ai") {
        listOf(
          recommendation(fix.id, 0.95, "ai.fix", "AI can repair this error", "ai"),
        )
      },
    )

    val result = ActionRecommendationResolver().resolve(
      ActionRecommendationRequest(context, listOf(fix, quickFix), limit = 5),
      recommenders,
    )

    assertEquals(listOf(fix.id, quickFix.id), result.recommendations.map { it.actionId })
    assertEquals(0.95, result.recommendations.first().score, 0.0)
    assertEquals(context.id, result.contextId)
    assertEquals(context.revision, result.contextRevision)
  }

  @Test
  fun timedOutRecommenderIsReportedWithoutFailingOtherRecommendations() = runBlocking {
    val action = definition("editor.quick-fix")
    val result = ActionRecommendationResolver(timeoutMillis = 10L).resolve(
      ActionRecommendationRequest(context(), listOf(action)),
      listOf(
        recommender("slow") {
          delay(100L)
          listOf(recommendation(action.id, 0.9, "slow", "slow", "slow"))
        },
        recommender("fast") {
          listOf(recommendation(action.id, 0.7, "fast", "fast", "fast"))
        },
      ),
    )

    assertEquals(0.7, result.recommendations.single().score, 0.0)
    assertEquals("slow", result.failures.single().recommenderId)
  }

  @Test
  fun duplicateRecommenderIdsAreRejected() {
    val same = recommender("same") { emptyList() }
    val exception = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        ActionRecommendationResolver().resolve(
          ActionRecommendationRequest(context(), emptyList()),
          listOf(same, same),
        )
      }
    }
    assertTrue(exception.message.orEmpty().contains("unique"))
  }

  @Test
  fun semanticBaselinePromotesQuickFixWhenDiagnosticSlotIsPresent() = runBlocking {
    val context = ActionContext(
      id = ActionContextId("editor-diagnostic"),
      revision = ActionRevision(4L),
      semantic = ActionSemanticContext.of(
        ActionSemanticSlot.DiagnosticError(
          code = "UNRESOLVED_REFERENCE",
          message = "Unresolved reference",
          severity = ActionSemanticSlot.DiagnosticError.Severity.ERROR,
        ),
      ),
    )
    val quickFix = ActionDefinition(
      id = ActionId("editor.quick-fix"),
      providerId = ActionProviderId("editor"),
      title = "Quick fix",
      keywords = listOf("quick-fix", "diagnostic"),
    )
    val aiFix = ActionDefinition(
      id = ActionId("editor.ai-fix"),
      providerId = ActionProviderId("editor"),
      title = "AI fix",
      keywords = listOf("ai-fix", "fix-diagnostic"),
    )

    val result = ActionRecommendationResolver().resolve(
      ActionRecommendationRequest(context, listOf(quickFix, aiFix)),
      listOf(SemanticActionRecommender()),
    )

    assertEquals(aiFix.id, result.recommendations.first().actionId)
    assertEquals("diagnostic.ai-fix", result.recommendations.first().reasonCode)
  }


  private fun context() = ActionContext(
    id = ActionContextId("editor-1"),
    revision = ActionRevision(3L),
  )

  private fun definition(id: String) = ActionDefinition(
    id = ActionId(id),
    providerId = ActionProviderId("test.provider"),
    title = id,
  )

  private fun recommendation(
    id: ActionId,
    score: Double,
    reasonCode: String,
    explanation: String,
    recommenderId: String,
  ) = ActionRecommendation(id, score, reasonCode, explanation, recommenderId)

  private fun recommender(
    id: String,
    block: suspend () -> List<ActionRecommendation>,
  ) = object : ActionRecommender {
    override val id: String = id
    override suspend fun recommend(request: ActionRecommendationRequest) = block()
  }
}
