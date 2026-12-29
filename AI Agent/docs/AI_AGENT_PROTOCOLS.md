# AI Agent Protocols and Model Integration

## 1. Protocol strategy

Protocols are boundary adapters, not the internal domain model. The Agent core consumes provider-neutral requests, normalized streaming events, tool descriptors and tool results. A protocol adapter translates external wire formats to those contracts and preserves provider-specific capabilities when available.

## 2. Model provider capabilities

A provider adapter declares supported capabilities instead of assuming every model supports every feature:
- text and multimodal input;
- streamed text and reasoning metadata;
- native tool/function calling;
- parallel tool calls;
- structured output / JSON schema;
- image, audio and video input/output;
- context window and output token limits;
- prompt caching;
- cancellation and usage accounting.

Model selection must validate the requested capability set before starting a run. Provider-specific reasoning fields remain metadata and must not be treated as instructions or tool authorization.

## 3. Protocol adapters

| Protocol / family | Purpose | Integration |
|---|---|---|
| OpenAI Chat Completions | Native OpenAI chat and tool calling | `:ai-agent:provider-openai` |\n| OpenAI-compatible Chat Completions | Third-party compatible chat endpoints | Isolated `:ai-agent:provider-compatible`; shares the low-level Chat Completions wire codec |
| OpenAI Responses | Stateful response and tool event model | Dedicated normalization adapter |
| Anthropic Messages | Content blocks, tool use and streaming | Existing Claude adapter through gateway |
| Gemini Developer API | Native GenerateContent, contents/systemInstruction, function calling and usage | `:ai-agent:chat-provider-gemini` bridge over `:ai-agent:provider-gemini` |
| Vertex AI Gemini | Vertex GenerateContent and Google Cloud authorization | `:ai-agent:chat-provider-vertex` bridge over `:ai-agent:provider-vertex`; independent Vertex endpoint, OAuth token SPI and SSE handling |
| MCP | Discover and invoke external tools/resources/prompts | Existing MCP client/server integration |
| A2A | Optional agent-to-agent discovery and task delegation | Later phase; explicit trust boundary |
| Local model runtimes | On-device or user-managed local inference | Pluggable transport/runtime; no vendor lock-in |

Do not claim wire-level equivalence between these protocols. Each adapter must have contract tests using captured, sanitized fixtures and provider-specific error mapping.

## 4. Streaming normalization

Normalize stream events into:
- response started;
- text delta;
- reasoning metadata delta (when exposed);
- tool call started / argument delta / completed;
- usage update;
- response completed;
- provider error;
- cancellation.

Partial JSON tool arguments must never be executed. Dispatch only after a complete call has been assembled, parsed, schema-validated and checked by the permission engine. Stream consumers must support backpressure and cancellation.

## 5. MCP integration

MCP tools are remote capabilities. Discovery metadata is untrusted until validated. Record server identity, transport, declared capabilities, schema, trust state and connection lifecycle. Enforce per-server and per-tool grants. A remote server cannot grant itself file, shell, network or project access. Tool output is untrusted input and is subject to size limits and redaction.

## 6. Credential handling

Credentials are stored in the platform's secure credential storage and referenced by opaque IDs. Never put API keys in model prompts, tool schemas, exception strings, traces, exported run logs or skill files. Support per-provider endpoint configuration, request timeouts, retry budgets and user-visible quota errors.

## 7. Compatibility

Provider adapters expose protocol/version metadata and tested capability flags. Unknown fields are preserved only in bounded diagnostic metadata; they are not allowed to override normalized identity, permission or run-state fields.
