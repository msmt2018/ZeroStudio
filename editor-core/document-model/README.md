# document-model

Canonical document identity, 64-bit byte offsets, versions, snapshots, edit transactions, dirty state and lifecycle orchestration.

## Current integration

- Public contracts are defined in `:editor-core:editor-api`.
- This module depends on `:editor-core:document-storage`, which owns the Piece Tree text buffer.
- The public-to-Piece-Tree coordinate bridge must explicitly map UTF-8 byte offsets to Piece Tree UTF-16 offsets. It must not cast or truncate offsets.
- A complete `EditorDocument` implementation, byte-offset index, atomic multi-document transaction coordinator and document lifecycle controller remain implementation work; the existence of the storage module does not claim these are complete.

No duplicate buffer implementation belongs here.
