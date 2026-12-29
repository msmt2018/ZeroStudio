# AI Agent MCP

This module owns the Agent-side MCP server configuration, connection state, protocol-facing operation contract, and connection lifecycle. It is a pure Kotlin/JVM module and has no dependency on the legacy `:core:chatai` runtime or Android APIs.

## Current contracts

- `McpServerConfig`: stable server identity, transport kind, endpoint, non-secret headers, credential-vault reference, enablement, and request timeout.
- `McpProtocolConnector`: boundary for a concrete MCP SDK transport adapter.
- `McpProtocolConnection`: initialized protocol session with first-class tools, resources, and prompts operations.
- `McpClientManager`: serialized config reconciliation, connect/disconnect, catalog refresh, operation dispatch, state snapshots, and deterministic `closeAndJoin()`.

The manager deliberately does not store bearer tokens in serialized configuration. A transport adapter must resolve `credentialReference` through the credential vault and must not expose secret values in snapshots or logs.

## Protocol adapter boundary

The connector must implement the MCP initialization handshake and negotiated protocol version/capabilities before returning a connection. It must map the negotiated server's tools, resources, and prompts to the module contracts and preserve JSON-RPC errors, cancellation, server notifications, and transport close/error signals.

Supported configuration transport identifiers are STDIO, SSE, and Streamable HTTP. At this stage, only the lifecycle and connector contracts are implemented here; concrete SDK-backed transports, stdio process supervision, automatic reconnect/resumption, resource subscriptions, server notifications, and permission-gated Agent Tool registration remain pending. Do not treat the transport enum as proof that all three transports are operational.

## Lifecycle

Host owners should call `closeAndJoin()` from a suspending lifecycle boundary to await transport teardown. `close()` is a best-effort AutoCloseable bridge that schedules teardown on the manager-owned scope. Reconciliation rejects duplicate server IDs and replaces changed configurations rather than retaining stale sessions.

## Verification

Unit tests cover initial catalog publication, config replacement/removal, disabled servers, duplicate IDs, failed initialization cleanup, and manager shutdown. CI compiles and tests this module through `:ai-agent:mcp:compileTestKotlin` and `:ai-agent:mcp:test`.
