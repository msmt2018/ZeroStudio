# document-paging

Production page-index, bounded resident-window cache, page leases, cross-page continuation and viewport prefetch coordination for the single logical document.

## Runtime ownership

- `document-engine` remains the only authoritative text/Piece Tree owner.
- Page indices and descriptors use canonical UTF-8 `Long` byte offsets and immutable document versions.
- Resident pages are cache entries, never independent documents or mutable text authorities.
- Cache admission is byte-budgeted; pinned leases cannot be evicted or silently replaced.
- Boundary resolution handles UTF-8 scalar and CRLF seams. Long-line windows are bounded and do not materialize the complete logical line.

## Prefetch lifecycle

- `PagePrefetchDemandKey` identifies replaceable viewport demand by document, version and engine generation.
- `PageRequestKey` identifies reusable immutable page content by document, version and page index. Generation is intentionally excluded so a newer viewport generation can share an already-running read for the same committed page.
- `PageRequestDeduplicator` reference-counts waiters. Cancelling one demand releases only its reference; the underlying read is cancelled when the final waiter leaves.
- `PagePrefetchScheduler` bounds concurrent reads, propagates loader failures to the requesting coroutine, supports document/version/generation-scoped cancellation, exposes bounded diagnostics and closes synchronously without taking ownership of the caller's scope.
- A shared page loader receives the exact `PageRequestKey` and must acquire/release its own version-bound snapshot lease. It must not borrow a snapshot lease owned by a replaceable viewport demand.

## Validation status

Focused JVM regression sources cover concurrency limits, cross-generation sharing, cancellation reference counts, close behavior, failure propagation and retry. Source presence is not a test result. Exact-head Gradle BUILD / UNIT_TEST and device-level 100 MiB acceptance remain separate gates.


## Viewport demand and transient load-memory budget

- `ViewportPageDemandAdapter` resolves measured viewport byte ranges against the exact immutable page index and excludes all visible pages from speculative prefetch. EOF and empty-document anchors are explicit.
- `PagePrefetchDemandController` owns only the latest session demand. New generations cancel and join prior demand; it does not close the shared scheduler or caller scope.
- `PageLoadByteBudget` separately accounts transient in-flight decode memory. The coordinator reserves a conservative 2× UTF-8 page extent before acquiring a snapshot/read, then releases it after cache admission or any exceptional/cancellation path.
- Transient load reservations and resident page leases are different ownership classes and must not be added together as if they were the same resource. Inspect `PageLoadByteBudgetStatistics` and `DocumentPageCache.statistics()` independently.

The adapter/controller are source-level integration components; actual Compose viewport wiring, PDE attach/detach orchestration and legacy fragment-cache migration remain open. No build/test/device/performance pass is implied by these sources.


Admission hard limits: the default page-load reservation queue is capped at 1,024 waiters, and `PagePrefetchPolicy` caps each demand at 4,096 page indices. Saturation fails explicitly; do not raise these limits without memory and latency measurements.
