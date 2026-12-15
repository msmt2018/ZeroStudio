# paged-document-engine

Paged Document Engine (PDE) coordinates versioned page-window demand for one continuous logical document.

## Responsibility

- Own the page-session state machine and generation fencing.
- Coordinate bounded reads against immutable `DocumentSnapshot` versions.
- Route page demand to the single `:editor-core:document-paging` cache/lease implementation.
- Coordinate visible-window replacement, prefetch demand and stale-page invalidation.
- Expose lifecycle/metrics to editor-viewport and other consumers.

## Non-ownership

PDE does not own document text, Piece Tree roots, undo/redo, file streams, encoding policy, decoded cache storage or Compose UI. The document model owns edits and versions; document-storage owns Piece Tree; document-paging owns page cache and leases; document-io owns provider/encoding/streaming.

## Initial production sources

- `PagedDocumentEngineState.kt`: immutable engine lifecycle and window state.
- `PagedDocumentStateMachine.kt`: synchronized transition guard with generation fencing and range/version validation.

These are production state-management components, not sample code. Full request orchestration is the next milestone and is not yet marked WIRED.

## Architecture and delivery

- [Architecture, data structures and algorithms](../../docs/Development-Plan/editor/paged-document-engine/PAGED_DOCUMENT_ENGINE_ARCHITECTURE.md)
- [Detailed development plan](../../docs/Development-Plan/editor/paged-document-engine/PAGED_DOCUMENT_ENGINE_DEVELOPMENT_PLAN.md)
- [Production source file map](../../docs/Development-Plan/editor/paged-document-engine/PAGED_DOCUMENT_ENGINE_SOURCE_FILE_MAP.md)
- [Test process and test source map](../../docs/Development-Plan/editor/paged-document-engine/PAGED_DOCUMENT_ENGINE_TEST_SOURCE_FILE_MAP.md)

## Invariants

- One DocumentId / one logical document / one authoritative Piece Tree.
- All public global ranges are UTF-8 byte offsets using Long.
- Every page is bound to an immutable DocumentVersion and engine generation.
- Page boundaries never become edit, line, token or grapheme boundaries.
- Non-empty reads must make forward progress.
- Cache, prefetch, active leases and all downstream windows have explicit budgets.
- No full-file String/CharArray/ByteArray in the large-document path.
- 100 MiB bounded-memory support remains unverified until backing-source storage and device profiling pass.


## Prefetch source increment

The document-paging module includes bounded directional page demand, a prefetch policy, and a coroutine scheduler that limits active loads and shares an in-flight result for matching document/version/generation/page keys. This implementation is a source milestone only. It remains unconnected to viewport/PDE lifecycle and byte-reservation accounting; it is not claimed fully wired or validated.


## Latest paging integration source

The document-paging implementation now includes:
- viewport byte-range to page-demand conversion with all visible pages excluded from speculative prefetch;
- per-session latest-demand replacement using monotonic generations;
- FIFO weighted transient decoded-memory reservations, with a bounded waiter queue and a 2× UTF-8 extent reservation before snapshot reads;
- a hard cap of 4,096 page identities per prefetch demand.

These are SOURCE / TEST SOURCE components. The Compose viewport callback and full PagedDocumentEngine attach/read/detach orchestration are still not wired. The new cache is not yet the sole cache authority while the legacy Piece Tree fragment server remains active.
