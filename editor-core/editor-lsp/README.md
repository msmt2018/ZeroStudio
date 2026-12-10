# editor-lsp

LSP4J session lifecycle, server orchestration, document synchronization and request routing.

## Production implementation

- LSP4J initialize/initialized/shutdown/exit lifecycle with UTF-16 encoding negotiation.
- Session registry and per-document version-aware request cancellation.
- Capability-negotiated document synchronization.
- `LspServerSessionManager` starts enabled registered definitions over the resolved process/socket/Termux transport and registers initialized sessions by language ID.
- LSP document lifecycle and bounded full-sync behavior.

Feature-specific LSP facades, full WorkspaceEdit transaction execution, URI/workspace mirror integration, restart policy and complete integration tests remain subsequent milestones. Do not mark an LSP feature supported until it is capability-gated, wired and tested.
