# editor-lsp-client

LSP4J launcher and byte-stream transports for language servers.

## Production implementation

- `Lsp4jClientConnector` creates the remote `LanguageServer` proxy using the official LSP4J `LSPLauncher`.
- `ForwardingLanguageClient` forwards official LSP4J callbacks to editor-owned handlers, including diagnostics, workspace/applyEdit, dynamic capability registration, progress and refresh requests.
- `ProcessLspTransport` reserves stdout for JSON-RPC and drains stderr independently.
- `LspServerTransportFactory` resolves process, socket and auto registrations.
- The `TermuxCommandLauncher` contract stays in `:editor-core:editor-lsp`; `AndroidTermuxCommandLauncher` is implemented by the separate `:editor-core:editor-lsp-android` adapter module, which owns Android `Context`/`Intent` integration.
- `LspProcessLauncher` allows the host app to inject its Android toolchain/linker-aware process launcher. The direct ProcessBuilder launcher is the default fallback, not a replacement for host toolchain policy.

The module never writes LSP frames itself; all protocol framing and message dispatch remain in LSP4J.
