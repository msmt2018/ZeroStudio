# Gemini Developer API Chat Gateway Bridge

This module adapts the native Gemini Developer API `GenerateContent` implementation to the provider-neutral `:ai-agent:chat-runtime` gateway.

- Uses native Gemini request fields: `contents`, `systemInstruction` and `generationConfig`.
- Keeps Gemini Developer API separate from Vertex AI Gemini. The profile must use `ProviderProtocol.GEMINI`.
- Maps text, thought-marked text, function calls, usage metadata, candidate finish reasons and structured Google API errors.
- Replays historical assistant function calls as `functionCall` parts and tool results as `functionResponse` parts.
- Maps temperature, top-P, maximum output tokens and stop sequences to Gemini generation configuration.
- The bridge does not execute functions. Agent Runtime owns tool authorization and execution.
- The current chat request contract does not expose provider-neutral function declarations, so this bridge preserves historical calls/results but cannot advertise new function declarations yet.
- Image and file references are rejected until an attachment resolver can construct protocol-valid Gemini parts. Local content URIs are never sent.
- A stream is successful only when at least one candidate has an explicit `finishReason`. EOF without that provider terminal signal raises an incomplete-stream error and becomes a failed generation.

Thought signatures and non-text multimodal parts remain provider-level data. The current provider-neutral chat model has no durable field for Gemini thought signatures, so they are not fabricated or mapped to unrelated metadata.
