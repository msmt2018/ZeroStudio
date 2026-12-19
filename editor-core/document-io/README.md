# document-io

Document resource access, streaming open/decode, encoding and line-ending fidelity, streaming save/atomic replacement, external-change/reload coordination, and crash recovery.

## Architecture and source map

- [Complete architecture and runtime specification](docs/document-io.md)
- [Complete production and test source file map](docs/document-io-source-file-map.md)
- [Crash recovery requirements](docs/document-recovery.md)

## Current implementation status

This module is still a scaffold: it currently has no production Kotlin/Java implementation files and no test source files. The documents above are target specifications, not evidence of implemented or validated functionality.

## Module boundaries

- `:editor-core:editor-api` owns stable document, lifecycle, encoding and large-document contracts.
- `:editor-core:document-engine` owns the authoritative Piece Tree and document snapshots.
- `:editor-core:document-paging` owns page cache and prefetch.
- `:editor-core:document-io` owns external byte resources and the I/O lifecycle only.

## Non-negotiable constraints

- One logical document; no page-as-document model or duplicate text buffer.
- Canonical editor offsets are 64-bit UTF-8 byte offsets; Piece Tree UTF-16 offsets remain internal.
- No unbounded whole-file allocation or blocking I/O on the main thread.
- Preserve source charset/BOM, mixed line endings, final-newline state and invalid-byte evidence according to explicit policy.
- Save immutable snapshot versions and use atomic replacement where requested; never silently weaken guarantees.
- Recovery journal is separate from undo/redo and replays only validated committed transactions.
- Preserve upstream license and provenance notices for any migrated code.
