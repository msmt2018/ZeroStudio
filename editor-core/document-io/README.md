# document-io

Document resource access, streaming open/decode, encoding and line-ending fidelity, streaming save/Save As, external-change/reload coordination, and crash recovery.

## Architecture and source map

- [Complete architecture and runtime specification](docs/document-io-complete-design.md)
- [Complete production and test source file map](docs/document-io-source-file-map-complete.md)
- [Implementation notes and runtime constraints](docs/document-io.md)
- [Crash recovery format and lifecycle](docs/document-recovery.md)

## Implementation status

The `design/document-io-complete-architecture` branch now contains the expanded source pass: 94 production Kotlin files, 62 JVM test files and one Android instrumentation test file. Added source includes provider identity/capability resolution, open consistency validation, structured operation scope, encoding sample round-trip validation, same-target save serialization, explicit atomicity negotiation, external observation/source registries, host reload transaction contract, recovery startup scanning/quarantine/durability state, redacted trace contract, benchmark fixtures and host binding/runtime-health DTOs.

**Validation is not yet complete.** No Gradle compile/test or Android device instrumentation result has been recorded for this branch. Do not treat the presence of source or tests as a successful build.

Build/test/device gates are still being verified on the latest branch head. Known integration boundaries are documented in the complete source map:
- host supplies the atomic Piece Tree replacement action for reload;
- host supplies checkpoint restoration for recovery full-replacement records;
- source re-decode now streams the original bytes and delegates the atomic swap to the host transaction; opaque invalid-byte preservation still requires editor-api/document-engine semantics;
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
