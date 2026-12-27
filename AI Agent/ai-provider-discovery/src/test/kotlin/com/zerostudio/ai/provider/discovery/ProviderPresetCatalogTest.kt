package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderPresetCatalogTest {
    @Test
    fun includesExistingChatAiPresetsAndNativeProtocols() {
        val ids = ProviderPresetCatalog.all.map { it.id.value }.toSet()

        assertTrue(ids.containsAll(setOf(
            "rikkahub",
            "openai",
            "google-gemini",
            "aihubmix",
            "siliconflow",
            "deepseek",
            "openrouter",
            "vercel-ai-gateway",
            "tokenpony",
            "aliyun-bailian",
            "volcengine-ark",
            "moonshot",
            "zhipu",
            "stepfun",
            "302ai",
            "tencent-hunyuan",
            "xai",
            "ackai"
        )))
        assertEquals(
            ProviderProtocol.ANTHROPIC_MESSAGES,
            ProviderPresetCatalog.find(ProviderId("anthropic"))!!.profile.protocol
        )
        assertEquals(
            ProviderProtocol.OPENAI_RESPONSES,
            ProviderPresetCatalog.find(ProviderId("xai"))!!.profile.protocol
        )
    }

    @Test
    fun presetsDoNotContainCredentials() {
        ProviderPresetCatalog.all.forEach { preset ->
            assertNull(preset.profile.authentication.credentialRef)
        }
    }

    @Test
    fun vertexProfileRequiresAnExplicitCredentialReference() {
        val profile = ProviderPresetCatalog.vertexAi("project-1", "us-central1", "vertex-token")

        assertEquals(ProviderProtocol.VERTEX_AI_GEMINI, profile.protocol)
        assertEquals("vertex-token", profile.authentication.credentialRef)
        assertNotNull(profile.endpoint.baseUrl)
    }
}
