# editor-rendering

Visible text/token rendering primitives and draw scheduling; consumes bounded viewport/layout output.

## Status

Android Library module scaffold. Public APIs, implementation sources, dependency edges and tests will be introduced during the corresponding source-migration phase. This module intentionally has no placeholder runtime API and does not duplicate code from existing modules.

## Constraints

- Keep document offsets and versions consistent with the shared editor document model.
- Do not perform unbounded whole-file allocations or blocking I/O on the main thread.
- Preserve upstream license and provenance notices for migrated code.
