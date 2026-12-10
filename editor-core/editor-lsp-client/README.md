# editor-lsp-client

LSP4J launcher and byte-stream transports for language servers.

## Production implementation

- `Lsp4jClientConnector` creates the remote `LanguageServer` proxy using the official LSP4J `LSPLauncher`.
- `ForwardingLanguageClient` forwards official LSP4J callbacks to editor-owned handlers, including diagnostics, workspace/applyEdit, dynamic capability registration, progress and refresh requests.
- `ProcessLspTransport` reserves stdout for JSON-RPC and drains stderr independently.
- `LspServerTransportFactory` resolves process, socket and auto registrations.
- `AndroidTermuxCommandLauncher` starts configured Termux commands through the documented RUN_COMMAND service.
- `LspProcessLauncher` allows the host app to inject its Android toolchain/linker-aware process launcher. The direct ProcessBuilder launcher is the default fallback, not a replacement for host toolchain policy.

The module never writes LSP frames itself; all protocol framing and message dispatch remain in LSP4J.
