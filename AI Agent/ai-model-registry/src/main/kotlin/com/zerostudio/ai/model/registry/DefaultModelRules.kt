package com.zerostudio.ai.model.registry

import com.zerostudio.ai.provider.api.ModelCapability
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ModelModality

/**
 * Conservative compatibility hints inspired by the legacy ChatAI registry.
 * These rules are heuristics, not authoritative model cards. All inferred metadata
 * therefore retains CapabilityEvidence.UNKNOWN until a provider or user verifies it.
 */
object DefaultModelRules {
    val all = listOf(
        modelRule("openai-gpt-4o") {
            sequence("gpt", "4", "o")
            priority(20)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("openai-gpt-4-1") {
            sequence("gpt", "4", "1")
            priority(20)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("openai-reasoning-o-series") {
            sequence(tokenPattern("o"), tokenPattern("[0-9]+"))
            priority(15)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING, ModelCapability.REASONING)
        },
        modelRule("openai-gpt-5") {
            excluding(
                ModelMatcher.Sequence(listOf(Term.AnyOf(setOf("gpt")), Term.AnyOf(setOf("5")))),
                ModelMatcher.Sequence(listOf(Term.AnyOf(setOf("gpt")), Term.AnyOf(setOf("5")), Term.AnyOf(setOf("chat"))))
            )
            priority(10)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING, ModelCapability.REASONING)
        },
        modelRule("google-gemini") {
            sequence("gemini")
            priority(5)
            kind(ModelKind.CHAT)
            modalities(
                setOf(ModelModality.TEXT, ModelModality.IMAGE, ModelModality.AUDIO, ModelModality.VIDEO),
                setOf(ModelModality.TEXT)
            )
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("anthropic-claude") {
            sequence("claude")
            priority(5)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING, ModelCapability.REASONING)
        },
        modelRule("deepseek-reasoner") {
            sequence("deepseek", "r|reasoner")
            priority(20)
            kind(ModelKind.CHAT)
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING, ModelCapability.REASONING)
        },
        modelRule("deepseek-chat") {
            sequence("deepseek", "chat|v")
            priority(10)
            kind(ModelKind.CHAT)
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("qwen-family") {
            sequence("qwen")
            priority(5)
            kind(ModelKind.CHAT)
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("glm-family") {
            sequence("glm")
            priority(5)
            kind(ModelKind.CHAT)
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("kimi-family") {
            sequence("kimi")
            priority(5)
            kind(ModelKind.CHAT)
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("grok-family") {
            sequence("grok")
            priority(5)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("text-embedding") {
            sequence("embedding")
            priority(10)
            kind(ModelKind.EMBEDDING)
            modalities(setOf(ModelModality.TEXT), emptySet())
            abilities(ModelCapability.EMBEDDINGS)
        }
    )

    val registry = ModelCapabilityRegistry(all)
}
