package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol

data class ProviderPreset(
    val id: ProviderId,
    val displayName: String,
    val profile: ProviderProfile,
    val website: String? = null,
    val description: String? = null
)

object ProviderPresetCatalog {
    private fun compatible(
        id: String,
        name: String,
        baseUrl: String,
        website: String? = null
    ) = preset(
        id = id,
        name = name,
        baseUrl = baseUrl,
        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
        auth = ProviderAuthentication(ProviderAuthType.BEARER),
        website = website
    )

    private fun preset(
        id: String,
        name: String,
        baseUrl: String,
        protocol: ProviderProtocol,
        auth: ProviderAuthentication,
        website: String? = null,
        modelsPath: String = "models"
    ): ProviderPreset {
        val providerId = ProviderId(id)
        return ProviderPreset(
            id = providerId,
            displayName = name,
            profile = ProviderProfile(
                id = providerId,
                name = name,
                protocol = protocol,
                endpoint = ProviderEndpoint(
                    baseUrl = baseUrl,
                    modelsPath = modelsPath
                ),
                authentication = auth
            ),
            website = website
        )
    }

    /**
     * Presets reflect the existing ChatAI default provider catalog and add the native
     * Anthropic preset. A preset contains no credential; the user must add a secret to
     * the encrypted credential store and bind its reference before network access.
     */
    val all: List<ProviderPreset> = listOf(
        compatible("rikkahub", "RikkaHub", "https://api.rikka-ai.com/v1"),
        preset(
            "openai",
            "OpenAI",
            "https://api.openai.com/v1",
            ProviderProtocol.OPENAI_CHAT_COMPLETIONS,
            ProviderAuthentication(ProviderAuthType.BEARER),
            "https://openai.com"
        ),
        preset(
            "anthropic",
            "Anthropic Claude",
            "https://api.anthropic.com/v1",
            ProviderProtocol.ANTHROPIC_MESSAGES,
            ProviderAuthentication(ProviderAuthType.ANTHROPIC_API_KEY),
            "https://www.anthropic.com"
        ),
        preset(
            "google-gemini",
            "Google Gemini",
            "https://generativelanguage.googleapis.com/v1beta",
            ProviderProtocol.GEMINI,
            ProviderAuthentication(ProviderAuthType.GOOGLE_API_KEY),
            "https://ai.google.dev"
        ),
        compatible("aihubmix", "AiHubMix", "https://aihubmix.com/v1", "https://aihubmix.com"),
        compatible("siliconflow", "SiliconFlow", "https://api.siliconflow.cn/v1", "https://siliconflow.cn"),
        compatible("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "https://www.deepseek.com"),
        compatible("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai"),
        compatible("vercel-ai-gateway", "Vercel AI Gateway", "https://ai-gateway.vercel.sh/v1", "https://vercel.com/ai-gateway"),
        compatible("tokenpony", "TokenPony", "https://api.tokenpony.cn/v1", "https://www.tokenpony.cn"),
        compatible("aliyun-bailian", "Alibaba Cloud Model Studio", "https://dashscope.aliyuncs.com/compatible-mode/v1", "https://www.alibabacloud.com"),
        compatible("volcengine-ark", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3", "https://www.volcengine.com"),
        compatible("moonshot", "Moonshot AI", "https://api.moonshot.cn/v1", "https://www.moonshot.cn"),
        compatible("zhipu", "Zhipu AI", "https://open.bigmodel.cn/api/paas/v4", "https://www.zhipuai.cn"),
        compatible("stepfun", "StepFun", "https://api.stepfun.com/v1", "https://www.stepfun.com"),
        compatible("302ai", "302.AI", "https://api.302.ai/v1", "https://302.ai"),
        compatible("tencent-hunyuan", "Tencent Hunyuan", "https://api.hunyuan.cloud.tencent.com/v1", "https://cloud.tencent.com"),
        preset(
            "xai",
            "xAI",
            "https://api.x.ai/v1",
            ProviderProtocol.OPENAI_RESPONSES,
            ProviderAuthentication(ProviderAuthType.BEARER),
            "https://x.ai"
        ),
        compatible("ackai", "AckAI", "https://ackai.fun/v1", "https://ackai.fun")
    )

    fun find(id: ProviderId): ProviderPreset? = all.firstOrNull { it.id == id }

    fun vertexAi(
        projectId: String,
        location: String,
        credentialRef: String
    ): ProviderProfile {
        require(projectId.isNotBlank())
        require(location.isNotBlank())
        require(credentialRef.isNotBlank())
        val id = ProviderId("google-vertex-$projectId-$location")
        return ProviderProfile(
            id = id,
            name = "Google Vertex AI ($location)",
            protocol = ProviderProtocol.VERTEX_AI_GEMINI,
            endpoint = ProviderEndpoint(
                baseUrl = "https://aiplatform.googleapis.com/v1/projects/$projectId/locations/$location",
                modelsPath = "models"
            ),
            authentication = ProviderAuthentication(
                type = ProviderAuthType.BEARER,
                credentialRef = credentialRef
            )
        )
    }

    fun ollama(baseUrl: String = "http://127.0.0.1:11434"): ProviderProfile {
        val id = ProviderId("ollama-local")
        return ProviderProfile(
            id = id,
            name = "Ollama",
            protocol = ProviderProtocol.OLLAMA,
            endpoint = ProviderEndpoint(
                baseUrl = baseUrl,
                modelsPath = "api/tags"
            )
        )
    }
}
