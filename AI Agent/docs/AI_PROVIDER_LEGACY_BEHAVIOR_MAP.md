# Legacy ChatAI Provider Behavior Map

This document records the behavior reference used by the independent ZeroStudio provider implementation. No legacy source file is copied or moved, and the new modules do not depend on `:core:chatai:ai`.

| Legacy reference | Observed behavior | New implementation |
|---|---|---|
| `provider/Provider.kt` | Provider exposes model listing, text generation, streaming, embeddings, image generation/editing and balance operations | `:ai-agent:provider-api` owns protocol-neutral provider contracts; generation interfaces will be added with their dedicated protocol slices |
| `provider/ProviderSetting.kt` | OpenAI, Google and Claude settings carry endpoints, auth, model overrides and provider options; Compose description lambdas are UI-only | `ProviderProfile`, `ProviderEndpoint`, `ProviderAuthentication`; secret values stay outside serializable profiles |
| `provider/ProviderManager.kt` | Registers OpenAI, Google and Claude implementations and resolves by setting type | Protocol-keyed adapter registry in `:ai-agent:provider-discovery` |
| `provider/Model.kt` | Model identity, kind, modalities, abilities, custom request fields and provider override | `ProviderModel`, `ModelKind`, `ModelCapabilities`, `ModelLimits`, raw metadata and override-field tracking |
| `providers/OpenAIProvider.kt::listModels` | GET `{baseUrl}/models`, Bearer auth, parse `data[].id` | `OpenAiModelsAdapter` |
| `providers/ClaudeProvider.kt::listModels` | GET `{baseUrl}/models`, `x-api-key`, `anthropic-version`, parse `data[].id` and `display_name` | `AnthropicModelsAdapter` |
| `providers/GoogleProvider.kt::listModels` | GET `models?pageSize=100`, Google API key or Vertex auth, filter supported generation methods and distinguish embedding | `GeminiModelsAdapter`, `VertexAiGeminiModelsAdapter` |
| `registry/ModelDsl.kt` | Token sequence, exact-ID, regex and negative-token matching DSL | Pending: independent capability registry; must preserve source evidence and avoid presenting name heuristics as verified provider metadata |
| `registry/ModelRegistry.kt` | Resolves model modalities and abilities from the model ID against curated definitions | Pending: capability catalog with explicit evidence and user override precedence |
| `app/.../DefaultProviders.kt` | Built-in OpenAI-compatible gateways plus OpenAI, Gemini and xAI protocol choices | `ProviderPresetCatalog` includes the discovered default endpoints and adds the native Anthropic preset |

## Important behavior decisions

1. OpenAI Chat Completions and OpenAI Responses have distinct protocol identities even though their model-list endpoint shape is shared.
2. OpenAI-compatible gateways are a protocol family, not a claim that every vendor supports every OpenAI feature.
3. Gemini API and Vertex AI are separate protocol profiles. Vertex authentication must be supplied through the credential resolver; service-account private keys are not stored in provider profiles.
4. The ChatAI provider settings include UI-only Compose description properties. Those are intentionally excluded from the provider API.
5. A model discovery operation fetches all pages before committing. HTTP errors, malformed JSON, repeated cursors, missing pagination cursors and empty results against an existing non-empty catalog leave the previous catalog unchanged.
6. User-defined models and user-overridden model fields survive successful refreshes.
7. The in-memory catalog store exists for deterministic tests only. Production persistence is a separate integration requirement.

## Source references

- `core/chatai/ai/src/main/java/me/rerere/ai/provider/Provider.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/ProviderManager.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/Model.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/providers/OpenAIProvider.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/providers/ClaudeProvider.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/provider/providers/GoogleProvider.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/registry/ModelDsl.kt`
- `core/chatai/ai/src/main/java/me/rerere/ai/registry/ModelRegistry.kt`
- `core/chatai/app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultProviders.kt`
