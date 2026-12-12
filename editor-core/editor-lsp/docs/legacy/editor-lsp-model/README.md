# editor-lsp-model

LSP4J protocol mapping and persisted language-server definitions. No transport startup or editor UI is implemented here.

## Production implementation

- Version-bound UTF-8 byte-offset ↔ LSP UTF-16 position mapping and LSP4J TextEdit transaction mapping.
- LSP4J didOpen/didChange/didSave/didClose parameter construction.
- Server capability resolution for NONE/FULL/INCREMENTAL, openClose and save.
- JSONC server definition parser with auto/process/socket connection variants, extension-to-languageId mapping and deterministic auto bridge ports.
- Per-server `servers/<id>.json` store: list/status, read/validation, unsaved draft creation from preset/template, atomic save and delete.

Definitions default to `enabled=false`. The app host supplies the storage directory (normally `getExternalFilesDir(null)/lsp/servers`); the module does not hard-code another app's package path.

All LSP protocol objects are official Eclipse LSP4J types. This module does not implement JSON-RPC or copy LSP DTOs.
