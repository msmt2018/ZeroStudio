# document-model

Canonical document identity, 64-bit offsets, versions, snapshots, edit transactions, dirty state and undo/redo contracts.

## Status

Android Library module scaffold. Public APIs, implementation sources, dependency edges and tests will be introduced during the corresponding source-migration phase. This module intentionally has no placeholder runtime API and does not duplicate code from existing modules.

## Constraints

- Keep document offsets and versions consistent with the shared editor document model.
- Do not perform unbounded whole-file allocations or blocking I/O on the main thread.
- Preserve upstream license and provenance notices for migrated code.
