# editor-model

Runtime implementations for editor-session state, cursor/selection state, pane state and presenter-independent editor configuration belong in this module.

Document revision, transaction, dirty/savepoint and Piece Tree coordinate ownership belong to `:editor-core:document-model`; they must not be duplicated here. The stable public contracts remain in `:editor-core:editor-api`.

## Implementation boundary

- Consume `:editor-core:editor-api` contracts; do not redefine public document or session DTOs.
- Do not own a second text buffer or Piece Tree instance.
- Do not place Compose UI, Sora engine internals, LSP transport or storage-provider I/O here.
- Session state must remain version-consistent with its referenced document and publish immutable snapshots.

The document revision primitives were moved to `:editor-core:document-model` to match the comprehensive source map. This module remains reserved for editor-session runtime implementation.
