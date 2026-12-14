# Paged Document Engine — Detailed Development Plan

> Module: `:editor-core:paged-document-engine`
> Architecture: see `PAGED_DOCUMENT_ENGINE_ARCHITECTURE.md`.
> Source map: see `PAGED_DOCUMENT_ENGINE_SOURCE_FILE_MAP.md`.
> Test map: see `PAGED_DOCUMENT_ENGINE_TEST_SOURCE_FILE_MAP.md`.
> This is a staged production plan; planned files are not completed implementation.

## 1. Delivery milestones

### PDE-0 — Module and state-machine foundation
- Add Android library Gradle module and include it in root settings.
- Establish strict dependency direction and package namespace.
- Implement immutable state model and generation-fenced state transition guard.
- Add state transition tests for attach, read, stale version, invalid progress, detach and terminal close.
- Acceptance: module configuration resolves; state-machine unit tests pass.

### PDE-1 — Document session and snapshot orchestration
- Implement `PagedDocumentEngine` as the single session coordinator for one EditorDocument.
- Attach/detach lifecycle; snapshot capture; document-change subscription; engine generation.
- Keep one active visible-window lease per session initially; close replaced lease exactly once.
- Expose StateFlow state; never expose a closed lease's window.
- Reject stale snapshots after a version changes during read.
- Cancellation must close temporary snapshots and leases in finally.
- Acceptance: attach/read/edit/detach/close race tests and lease leak tests pass.

### PDE-2 — Unified 64-bit page addressing
- Implement `DocumentPageIndex` in document-paging as specified in the existing source map.
- Global page coordinate is UTF-8 byte offset Long; Piece Tree UTF-16 Int is internal only.
- Add sparse checkpoint builder and version-bound lookup.
- Integrate page boundary resolver for UTF-8 scalar, CRLF and EOF.
- Acceptance: property-based round-trip for UTF-8/16/32 coordinate mappings and page-boundary fuzzing.

### PDE-3 — Cache/lease consolidation
- Migrate `PieceTreeDocumentFragmentServer` and its tests from document-storage to document-paging after `PieceTreeEditorDocument` owner migration removes the reverse dependency.
- Retire or replace `PieceTreePageCache`; do not leave two independently active cache owners.
- Implement descriptor, page lease, cache budget, pin accounting, invalidation and statistics.
- Use one cache implementation and one policy authority.
- Acceptance: LRU/pin/invalidation/close races, over-budget pinned behavior, no accounting underflow.

### PDE-4 — Prefetch and demand scheduling
- Deduplicate requests by document/version/range/policy/generation.
- Priority queue with VISIBLE, NEAR_VIEWPORT, BACKGROUND ordering.
- Bounded semaphore and byte reservation.
- Cancel obsolete requests on scroll reversal, jump, edit, reload and close.
- Acceptance: deterministic scheduler tests, no duplicate in-flight fetch, cancellation and fairness tests.

### PDE-5 — Virtual backing source and low-residency storage
- Add source-backed immutable original pieces to document-storage, retaining Piece Tree as the only logical text structure.
- Add seekable source abstraction and spool-to-file fallback for non-seekable providers in document-io.
- Keep edit payloads in bounded append-only edit storage; avoid full original-text String materialization.
- Snapshot roots retain backing-source generations; compaction creates a new generation and waits for old leases.
- Preserve exact source bytes, encoding, BOM, mixed EOL, final newline and opaque invalid-byte spans.
- Acceptance: memory instrumentation proves bounded resident page payload; byte-for-byte round trip under edit/undo/redo and crash/close races.

### PDE-6 — Long lines and cross-page processing
- Implement LongLineSegmentIndex with sparse per-line checkpoints.
- Add continuation contracts for search, parser, tokenizer, layout and diff.
- Carry state across scalar/surrogate/CRLF/token/regex boundaries.
- Never require a complete logical line to fit in memory.
- Acceptance: 10 MiB single-line fixture; incremental search/parse/layout and random seek.

### PDE-7 — Consumer integration
- editor-viewport sends visible range + overscan demand.
- editor-layout requests bounded line/segment windows and reports needed continuation.
- editor-search scans pages incrementally and returns exact versioned byte ranges.
- editor-treesitter uses page windows or storage-backed parse input with explicit native memory budget.
- document-io streams save from immutable snapshots; PDE never builds a whole-file output buffer.
- Acceptance: integration fixtures and stale-result rejection.

### PDE-8 — Stress, device and performance qualification
- Run 1/10/100 MiB, million-line, long-line, Unicode and EOL matrix.
- Test cold open, first viewport, random seek, sequential scroll, edit, multi-page edit, undo/redo, search, save and recovery.
- Capture heap/PSS/native metrics, page latency and GC/frame traces.
- Acceptance: report contains device, OS, dataset hash, commit SHA, budgets, raw measurements and pass/fail thresholds.

## 2. Engineering rules

- No page-local editing model. All edits use document-model transactions.
- No duplicate full text, duplicate Piece Tree or second authoritative cache.
- All page payloads are immutable and version-bound.
- All offsets/ranges crossing module boundaries are UTF-8 bytes Long.
- Every asynchronous request carries engine generation and document version.
- No unbounded coroutine launch, queue, channel or cache.
- Cancellation and close must release snapshot and page leases.
- Memory budget accounting must be explicit and observable.
- A failed index/cache build degrades to bounded snapshot scanning; it never corrupts document content.
- Do not call the 100 MiB target complete until low-residency backing storage and device profiling pass.

## 3. Dependencies

Initial Gradle dependencies:
- `:editor-core:editor-api` — public document/snapshot/fragment contracts.
- `:editor-core:document-model` — EditorDocument identity/version/transaction owner.
- `:editor-core:document-paging` — one page index/cache/lease implementation.
- Kotlin coroutines — bounded asynchronous coordination and StateFlow.

The module must not depend on Compose, Sora, LSP4J transport, Tree-sitter native runtime or app UI.

## 4. Delivery gates

| Gate | Required evidence |
|---|---|
| SPEC | architecture and source map reviewed |
| SOURCE | non-placeholder implementation exists |
| WIRED | called by real EditorDocument/viewport consumer |
| BUILD | exact-head Gradle compile succeeds |
| UNIT_TEST | exact-head unit tests pass |
| INTEGRATION | real document + paging server lifecycle tests pass |
| DEVICE | Android device/OS test report |
| PERF | repeatable large-file memory/latency report |



### PDE prefetch milestone continuation

The document-paging module now provides a first production prefetch demand/policy/scheduler layer. It is intentionally not marked WIRED: the viewport overscan adapter, PDE generation lifecycle, byte budget reservation, and cancellation reference-count proof are still required before it becomes an authoritative production path. Update acceptance to require integration-level tests with real snapshot reads, stale generation rejection, and release of all in-flight/lease counters after cancellation.


### PDE-4 continuation — viewport demand ownership and byte-budgeted reads

The document-paging layer now contains:
- A viewport-range adapter that resolves the visible half-open byte range against the exact immutable page index, excludes all visible pages from speculative demand, and handles EOF/empty documents.
- A per-session demand controller that accepts monotonically increasing generations, cancels and joins superseded work, and never closes the shared scheduler/caller scope.
- A FIFO weighted in-flight byte budget. The page coordinator reserves a conservative upper bound of two decoded heap bytes per indexed UTF-8 byte before acquiring a snapshot or starting a read; the reservation is released after cache admission or in all failure/cancellation paths.

This is SOURCE / TEST SOURCE, not yet WIRED to the actual Compose viewport callback or a complete PagedDocumentEngine session. Next required work remains: bind attach/detach and document-change listeners to the demand controller; create safe page indices from the authoritative storage coordinate index; route active visible-window leases to the host; then migrate the legacy fragment server/cache without dual cache authority.


Bounded work admission: the in-flight byte reservation queue is capped (default 1,024 queued requests), and a single prefetch demand is capped at 4,096 page identities. Queue saturation is an explicit admission failure rather than an unbounded suspended-coroutine backlog.

Demand replacement race correction: superseded work is cancelled synchronously before the replacement lazy Job starts; the replacement joins the previous Job before executing. This prevents a rapidly superseded lazy Job from skipping its own cancellation body and orphaning older work. A dedicated regression test is source-present; execution remains unverified.
