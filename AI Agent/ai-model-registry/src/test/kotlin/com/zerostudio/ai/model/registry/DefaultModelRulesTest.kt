package com.zerostudio.ai.model.registry

import com.zerostudio.ai.provider.api.ModelCapability
import com.zerostudio.ai.provider.api.ModelKey
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultModelRulesTest {
    @Test
    fun knownModelFamiliesReceiveOnlyUnverifiedHints() {
        val gpt = DefaultModelRules.registry.resolve(model("gpt-4o"))
        val deepseek = DefaultModelRules.registry.resolve(model("deepseek-r1"))
        val embedding = DefaultModelRules.registry.resolve(model("text-embedding-3-large"))

        assertEquals(ModelKind.CHAT, gpt.model.kind)
        assertTrue(gpt.model.capabilities.capabilities.contains(ModelCapability.TOOL_CALLING))
        assertEquals("UNKNOWN", gpt.model.capabilities.evidence.name)

        assertTrue(deepseek.model.capabilities.capabilities.contains(ModelCapability.REASONING))
        assertEquals(ModelKind.EMBEDDING, embedding.model.kind)
        assertTrue(embedding.model.capabilities.capabilities.contains(ModelCapability.EMBEDDINGS))
    }

    @Test
    fun registryDoesNotInventModelLimits() {
        val resolution = DefaultModelRules.registry.resolve(model("gemini-2.5-pro"))
        assertNull(resolution.model.limits.contextWindowTokens)
        assertNull(resolution.model.limits.maxOutputTokens)
    }

    private fun model(id: String) = ProviderModel(
        key = ModelKey("test::$id"),
        providerId = ProviderId("test"),
        modelId = id,
        displayName = id
    )
}
