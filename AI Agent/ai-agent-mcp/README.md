# AI Agent MCP

This module owns Agent-side MCP server configuration, connection state, protocol operations, and connection lifecycle. It is a pure Kotlin/JVM module and has no dependency on the legacy core/chatai runtime or Android APIs.

## Current contracts

- McpServerConfig: stable server identity, transport kind, endpoint, non-secret headers, credential-vault reference, stdio argument vector, enablement, and request timeout.
- McpProtocolConnector: boundary for the official SDK transport adapter.
- McpProtocolConnection: initialized protocol session with first-class tools, resources, prompts, resource subscriptions, and an event stream.
- McpClientManager: serialized config reconciliation, connect/disconnect, catalog refresh, operation dispatch, event fan-out, state snapshots, and deterministic closeAndJoin().

The manager deliberately does not store bearer tokens in serialized configuration. HTTP credentials are resolved through McpCredentialResolver at connection time and are never included in snapshots or logs.

## Official SDK integration

McpSdkProtocolConnector uses io.modelcontextprotocol:kotlin-sdk:0.16.0. The SDK owns JSON-RPC framing, initialize/initialized handshake, protocol-version compatibility validation, capability checks, request correlation, and transport message processing. SDK 0.16.0 does not expose the server-selected protocol version after the handshake, so the Agent snapshot leaves that field null instead of incorrectly reporting the client-requested version.

Implemented transports:

- Streamable HTTP: SDK transport backed by a module-owned Ktor CIO client with SSE support for streaming responses.
- SSE: SDK compatibility transport. MCP deprecates the legacy SSE transport; use Streamable HTTP for new servers.
- STDIO: SDK transport backed by ProcessBuilder and an explicit executable plus commandArguments vector. It does not invoke a shell.

Tools, Resources, and Prompts catalogs follow pagination cursors. Repeated cursors and catalogs exceeding 1,000 pages fail closed. Tool calls, resource reads, prompt retrieval, and resource subscriptions are mapped into the stable Agent MCP contracts.

The SDK notification router forwards tools/resources/prompts list-changed notifications, resource-updated notifications, and remote logging messages. Each event is tagged with its server ID by McpClientManager. Catalog-change events trigger a bounded refresh through the manager's serialized lifecycle path. Progress is surfaced from SDK request-scoped progress callbacks; the SDK does not expose its internal progress token through that callback, so the adapter reports the operation and progress payload without inventing a token.

HTTP authorization is resolved from credentialReference. STDIO rejects HTTP headers and HTTP credential references. STDIO executable and arguments are passed directly to ProcessBuilder rather than through a shell.

## Remaining protocol work

- Manager-level reconnect/resume and expired-session replacement.
- Task-augmented tool execution.
- Permission-bound approval summaries.
- Agent application lifecycle wiring and credential-vault adapter.

The SDK handles its own Streamable HTTP SSE stream reconnection, but an expired server session requires a new MCP client connection. Host owners should call closeAndJoin() from a suspending lifecycle boundary to await transport teardown. close() is a best-effort AutoCloseable bridge.

## Verification

Unit tests cover manager connection state, config replacement/removal, disabled servers, duplicate IDs, failed initialization cleanup, in-flight call draining, catalog notification routing/refresh, resource subscriptions, and shutdown. CI compiles and tests through :ai-agent:mcp:compileTestKotlin and :ai-agent:mcp:test.


## Session recovery

Streamable HTTP session expiry is surfaced by the official SDK as a transport error when a
session-bound GET stream receives HTTP 404. The connector converts that signal into a typed
session-expired event. The manager drains in-flight calls, closes the expired transport, and
creates a new MCP client session. Reconnection uses a bounded exponential-backoff policy for
transient I/O, HTTP 408/425/429, and HTTP 5xx failures. Authentication failures (401/403),
invalid endpoint responses, cancellation, and non-transient protocol errors are not retried.
Tool calls are never replayed automatically because they may have side effects.
