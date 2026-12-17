package com.zerostudio.idea.actions.compose.recommendation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendationRequest
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendationResolver
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendationSnapshot
import com.zerostudio.idea.actions.core.recommendation.ActionRecommender
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Resolves contextual recommendations for the exact immutable ActionContext/Tree revision.
 *
 * Recommenders are host-supplied. AI/network implementations must enforce their own privacy,
 * consent, data-minimization and provider policy; this API passes semantic metadata and action
 * definitions, never selected source text. A stale context/tree automatically cancels the prior
 * recommendation calculation.
 */
@Composable
fun rememberActionRecommendations(
    context: ActionContext,
    snapshot: ActionTreeSnapshot,
    recommenders: Collection<ActionRecommender>,
    limit: Int = 5,
): ActionRecommendationSnapshot? {
    require(limit in 1..ActionRecommendationRequest.MAX_RECOMMENDATIONS)
    val stableRecommenders = recommenders.toList()
    val resolver = remember { ActionRecommendationResolver() }
    val result = produceState<ActionRecommendationSnapshot?>(
        initialValue = null,
        context.id,
        context.revision,
        snapshot,
        stableRecommenders,
        limit,
    ) {
        value = null
        if (snapshot.contextId != context.id || snapshot.contextRevision != context.revision) {
            return@produceState
        }
        value = resolver.resolve(
            ActionRecommendationRequest(
                context = context,
                candidates = snapshot.actionDefinitions(),
                limit = limit,
                treeRevision = snapshot.treeRevision,
                registryVersion = snapshot.registryVersion,
            ),
            stableRecommenders,
        )
    }
    return result.value
}

private fun ActionTreeSnapshot.actionDefinitions(): List<ActionDefinition> = buildList {
    fun visit(node: ResolvedActionTreeNode) {
        when (node) {
            is ResolvedActionTreeNode.Action -> if (node.state.visible) add(node.definition)
            is ResolvedActionTreeNode.Group -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Submenu -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    nodes.forEach(::visit)
}
