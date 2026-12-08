# document-paging

Global page index and bounded window cache: page loading, pinning, prefetch, accounting and eviction. Pages are cache windows, never separate documents.

## Status

Android Library module scaffold. Public APIs, implementation sources, dependency edges and tests will be introduced during the corresponding source-migration phase. This module intentionally has no placeholder runtime API and does not duplicate code from existing modules.

## Constraints

- Keep document offsets and versions consistent with the shared editor document model.
- Do not perform unbounded whole-file allocations or blocking I/O on the main thread.
- Preserve upstream license and provenance notices for migrated code.
