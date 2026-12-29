package com.zerostudio.ai.model.registry

import com.zerostudio.ai.provider.api.CapabilityEvidence
import com.zerostudio.ai.provider.api.ModelCapabilities
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ModelLimits
import com.zerostudio.ai.provider.api.ProviderModel

data class ModelRuleMatch(
    val ruleId: String,
    val score: Int,
    val priority: Int
)

data class ModelResolution(
    val model: ProviderModel,
    val matchedRules: List<ModelRuleMatch>,
    val usedHeuristics: Boolean
)

class ModelCapabilityRegistry(
    rules: Collection<ModelRule>,
    private val defaultCapabilities: ModelCapabilities = ModelCapabilities(),
    private val defaultLimits: ModelLimits = ModelLimits()
) {
    private val rules = rules.toList().also { source ->
        require(source.map(ModelRule::id).distinct().size == source.size) {
            "Model rule IDs must be unique"
        }
    }

    fun resolve(model: ProviderModel): ModelResolution {
        val tokens = tokenizeModelId(model.modelId)
        val matches = rules.mapNotNull { rule ->
            rule.matcher.score(model.modelId, tokens)?.let { score ->
                ModelRuleMatch(rule.id, score, rule.priority)
            }
        }.sortedWith(
            compareByDescending<ModelRuleMatch> { it.priority }
                .thenByDescending { it.score }
                .thenBy { it.ruleId }
        )
        val selected = matches.firstOrNull()?.let { match ->
            rules.first { it.id == match.ruleId }
        }

        val canInferCapabilities = model.capabilities.evidence == CapabilityEvidence.UNKNOWN &&
            "capabilities" !in model.overriddenFields
        val canInferKind = model.kind == ModelKind.UNKNOWN && "kind" !in model.overriddenFields
        val inferredCapabilities = selected?.capabilities ?: defaultCapabilities
        val inferredLimits = selected?.limits ?: defaultLimits

        val resolved = model.copy(
            kind = if (canInferKind) selected?.kind ?: model.kind else model.kind,
            capabilities = if (canInferCapabilities) {
                inferredCapabilities.copy(evidence = CapabilityEvidence.UNKNOWN)
            } else {
                model.capabilities
            },
            limits = if ("limits" !in model.overriddenFields &&
                model.limits.contextWindowTokens == null &&
                model.limits.maxOutputTokens == null
            ) inferredLimits else model.limits
        )
        return ModelResolution(
            model = resolved,
            matchedRules = matches,
            usedHeuristics = selected != null && (canInferCapabilities || canInferKind)
        )
    }

    fun resolveAll(models: Iterable<ProviderModel>): List<ModelResolution> =
        models.map(::resolve)
}
