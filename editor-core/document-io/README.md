# document-io

Document resource access, streaming open/decode, encoding and line-ending fidelity, streaming save/Save As, external-change/reload coordination, and crash recovery.

## Architecture and source map

- [Complete architecture and runtime specification](docs/document-io.md)
- [Production and test source file map](docs/document-io-source-file-map.md)
- [Crash recovery format and lifecycle](docs/document-recovery.md)

## Implementation status

The `design/document-io-complete-architecture` branch now contains the first complete source pass across provider routing, file/SAF adapters, streaming load/decode, packed line-ending metadata, streaming save/atomic file commit, external-change monitoring, recovery journal/checkpoint infrastructure, and focused test sources.

**Validation is not yet complete.** No Gradle compile/test or Android device instrumentation result has been recorded for this branch. Do not treat the presence of source or tests as a successful build.

Known integration boundaries are documented in the source map:
- host supplies the atomic Piece Tree replacement action for reload;
- host supplies checkpoint restoration for recovery full-replacement records;
- source re-decode and opaque invalid-byte preservation are not yet wired into the decode path;
- Android SAF cannot promise atomic replacement through the generic ContentResolver contract, so atomic saves fail explicitly.

## Module boundaries

- `:editor-core:editor-api` owns stable document, lifecycle, encoding and large-document contracts.
- `:editor-core:document-engine` owns the authoritative Piece Tree and document snapshots.
- `:editor-core:document-paging` owns page cache and prefetch.
- `:editor-core:document-io` owns external byte resources and the I/O lifecycle only.

## Non-negotiable constraints

- One logical document; no page-as-document model or duplicate text buffer.
- Canonical editor offsets are 64-bit UTF-8 byte offsets; Piece Tree UTF-16 offsets remain internal.
- No unbounded whole-file allocation or blocking provider/codec I/O on the main thread.
- Preserve source charset/BOM, mixed line endings and final-newline state according to explicit policy.
- Save immutable snapshot versions and use atomic replacement where requested; never silently weaken guarantees.
- Recovery journal is separate from undo/redo and replays only validated committed transactions.
- In-memory provider is test-only and lives under `src/test`.
- Preserve upstream license and provenance notices for any migrated code.
