# AI Provider Discovery

This module independently implements model-catalog discovery for ZeroStudio. It does not depend on `:core:chatai:ai`; that module is a behavior reference only.

## Supported discovery protocols

| Protocol | Discovery endpoint and behavior |
|---|---|
| OpenAI-compatible | Configured `GET /models`, reads `data[].id`, owner and creation metadata; supports `after` cursor pagination |
| OpenAI Chat Completions | Uses the OpenAI-compatible model-list shape while retaining its own protocol identity |
| OpenAI Responses | Uses the OpenAI-compatible model-list shape while retaining its own protocol identity |
| Anthropic Messages | Configured `GET /models`, `x-api-key`, `anthropic-version`, `limit=1000`, `after_id` pagination |
| Gemini API | `GET /models?pageSize=100`, Google API key header, supported generation method filtering, `nextPageToken` pagination |
| Vertex AI Gemini | Gemini model-list parser with a separately configured Vertex endpoint and bearer credential |
| Ollama | Configurable endpoint, normally `GET /api/tags`, reads local model names and family metadata |

OpenAI Responses and Chat Completions are distinct protocol identities. This module currently shares their model-catalog shape; it does not claim their generation request/stream formats are interchangeable.

## Provider presets

`ProviderPresetCatalog` includes the provider presets found in the existing ChatAI default catalog: RikkaHub, OpenAI, Gemini, AiHubMix, SiliconFlow, DeepSeek, OpenRouter, Vercel AI Gateway, TokenPony, Alibaba Cloud Model Studio, Volcengine Ark, Moonshot AI, Zhipu AI, StepFun, 302.AI, Tencent Hunyuan, xAI and AckAI. It adds a native Anthropic preset.

The presets contain endpoints and protocol metadata only. They never contain API keys. Store credentials in the host application's encrypted credential store and bind a `credentialRef` to the provider profile.

## Synchronization guarantees

- Pages are fetched completely before a catalog write occurs.
- A repeated pagination cursor and a pagination response without a cursor fail closed.
- A failed request leaves the last successful catalog untouched.
- An empty upstream response cannot erase a previously non-empty catalog.
- User-defined models remain in the catalog.
- User-overridden display name, kind, capabilities and limits survive provider refresh.
- User enabled/favorite choices survive refresh.
- Previously discovered models missing from a successful refresh are retained as disabled stale entries.

`InMemoryProviderModelCatalogStore` is a reference implementation for tests. Production integration must supply a persistent store implementation and encrypted credential resolver; those are intentionally not faked in this module.

## Integration

Register the modules in `settings.gradle.kts` and depend on:

- `:ai-agent:provider-api`
- `:ai-agent:provider-discovery`

Construct `ModelDiscoveryService` with `defaultModelDiscoveryAdapters(okHttpClient)`, a `ProviderCredentialResolver`, and a persistent `ProviderModelCatalogStore`. Call `synchronize(profile)` from an IO-capable coroutine scope. Do not invoke network discovery on the UI thread.
