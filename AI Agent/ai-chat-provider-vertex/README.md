# Vertex AI Gemini Chat Gateway Bridge

This module bridges the native Google Cloud Vertex AI publisher-model GenerateContent adapter into the provider-neutral chat runtime.

- Requires `ProviderProtocol.VERTEX_AI_GEMINI`; it rejects Gemini Developer API profiles.
- Uses `:ai-agent:provider-vertex` and its independent regional Vertex endpoint, request path and OAuth bearer-token boundary.
- Accepts an injected `VertexAccessTokenProvider`. Host ADC is supplied by the separate `:ai-agent:provider-vertex-adc` module; no Google Auth Library is added to this bridge or Android provider graph.
- Maps system/context instructions, user/model history, historical function calls and function responses, generation options, thought-marked text, function calls, usage and finish reasons.
- Maps Vertex HTTP failures with status, Google status and request ID. HTTP 408/409/429/5xx are retryable.
- A stream succeeds only with an explicit primary-candidate finish reason or an explicit prompt block reason. Premature EOF becomes `VERTEX_INCOMPLETE_STREAM`.
- Does not execute tools. Authorization and execution remain Agent Runtime responsibilities.
- New function declarations cannot be advertised yet because `ChatModelRequest` has no provider-neutral tool specification field. Historical function calls/results are still serialized.
- Image/file references fail closed until an attachment resolver creates provider-valid parts. Content URIs are never sent to Vertex.

The provider-level Gemini candidate and usage data classes are reused as wire data contracts only. Endpoint construction, OAuth authentication, HTTP transport and stream handling remain Vertex-specific.
