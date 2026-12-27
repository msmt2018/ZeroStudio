package com.zerostudio.ai.model.registry

import com.zerostudio.ai.provider.api.CapabilityEvidence
import com.zerostudio.ai.provider.api.ModelCapabilities
import com.zerostudio.ai.provider.api.ModelCapability
import com.zerostudio.ai.provider.api.ModelKey
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ModelModality
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilityRegistryTest {
    private val rules = listOf(
        modelRule("gpt-5-chat") {
            sequence("gpt", "5", "chat")
            priority(20)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING, ModelCapability.TOOL_CALLING)
        },
        modelRule("gpt-5-general") {
            sequence("gpt", "5")
            priority(10)
            kind(ModelKind.CHAT)
            modalities(setOf(ModelModality.TEXT, ModelModality.IMAGE), setOf(ModelModality.TEXT))
            abilities(ModelCapability.STREAMING)
        },
        modelRule("embedding") {
            sequence("text", "embedding")
            priority(30)
            kind(ModelKind.EMBEDDING)
            modalities(setOf(ModelModality.TEXT), emptySet())
            abilities(ModelCapability.EMBEDDINGS)
        }
    )

    @Test
    fun higherPriorityAndMoreSpecificRulesAreReportedInDeterministicOrder() {
        val resolution = ModelCapabilityRegistry(rules).resolve(model("gpt-5-chat-latest"))
        assertEquals("gpt-5-chat", resolution.matchedRules.first().ruleId)
        assertEquals(ModelKind.CHAT, resolution.model.kind)
        assertTrue(resolution.model.capabilities.capabilities.contains(ModelCapability.TOOL_CALLING))
        assertTrue(resolution.usedHeuristics)
    }

    @Test
    fun providerVerifiedCapabilitiesAreNeverOverwritten() {
        val verified = ModelCapabilities(
            inputModalities = setOf(ModelModality.TEXT),
            outputModalities = setOf(ModelModality.TEXT),
            capabilities = emptySet(),
            evidence = CapabilityEvidence.PROVIDER_METADATA
        )
        val resolution = ModelCapabilityRegistry(rules).resolve(
            model("gpt-5-chat").copy(capabilities = verified)
        )
        assertEquals(verified, resolution.model.capabilities)
        assertFalse(resolution.usedHeuristics)
    }

    @Test
    fun explicitUserOverridesAreNeverOverwritten() {
        val source = model("gpt-5-chat").copy(
            kind = ModelKind.AUDIO,
            overriddenFields = setOf("kind", "capabilities")
        )
        val resolution = ModelCapabilityRegistry(rules).resolve(source)
        assertEquals(ModelKind.AUDIO, resolution.model.kind)
        assertEquals(source.capabilities, resolution.model.capabilities)
    }

    @Test
    fun exactRuleBeatsGenericSequence() {
        val registry = ModelCapabilityRegistry(
            rules + modelRule("exact") {
                exact("gpt-5-chat")
                priority(100)
                kind(ModelKind.CHAT)
            }
        )
        assertEquals("exact", registry.resolve(model("gpt-5-chat")).matchedRules.first().ruleId)
    }

    private fun model(id: String) = ProviderModel(
        key = ModelKey("test::$id"),
        providerId = ProviderId("test"),
        modelId = id,
        displayName = id
    )
}
