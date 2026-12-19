# document-io

Streaming load/save, encoding, BOM metadata, line-ending preservation, final-newline state and storage-provider adapters.

## Status

Architecture and implementation specification. Planned source files are not implemented until their source, wiring, tests and validation evidence exist. See [the complete architecture](document-io.md) and [the source file map](document-io-source-file-map.md).

## Constraints

- Keep document offsets and versions consistent with the shared editor document model.
- Do not perform unbounded whole-file allocations or blocking I/O on the main thread.
- Preserve upstream license and provenance notices for migrated code.
