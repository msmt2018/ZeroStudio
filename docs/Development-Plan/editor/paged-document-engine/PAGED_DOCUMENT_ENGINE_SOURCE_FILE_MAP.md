# Paged Document Engine — Production Source File Map

> Module: `:editor-core:paged-document-engine`
> Package root: `com.zerostudio.idea.editor.paged.engine`
> Status labels: EXISTING / SOURCE / WIRED / BUILD / UNIT_TEST / INTEGRATION / DEVICE / PERF / SPEC / MOVE / RETIRED.
> The map is additive to the 26-module Editor Core source map. It does not replace the existing `:document-paging` ownership of page cache primitives.

## 1. Current source files

| Path | Status | Responsibility | Notes |
|---|---|---|---|
| `src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentEngineState.kt` | SOURCE | Immutable session lifecycle states: Detached, Attaching, Ready, Loading, Stale, Failed, Closed | State only; no page text/cache ownership |
| `src/main/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentStateMachine.kt` | SOURCE | Synchronized legal transitions; generation fencing; version and range validation | No I/O, no storage mutation |
| `src/test/kotlin/com/zerostudio/idea/editor/paged/engine/PagedDocumentStateMachineTest.kt` | TEST SOURCE | Attach/read/version/stale/partial-progress/detach/close tests | BUILD / UNIT_TEST pending exact-head CI |

## 2. Planned production source map

### Session and orchestration
- `PagedDocumentEngine.kt` [NEW]: single-document session coordinator; attach/detach/close; snapshot capture; change subscription; request generation; StateFlow publication; active lease lifecycle.
- `PagedDocumentEngineConfig.kt` [NEW]: immutable page request, visible overscan, read budget, prefetch concurrency and lifecycle policy; validates all bounds.
- `PagedDocumentWindowController.kt` [NEW]: visible window demand, bounded continuation, replacement lease handoff and stale-version rejection.
- `PagedDocumentRequestToken.kt` [NEW]: document ID/version/engine generation/range/policy revision token for every asynchronous operation.
- `PagedDocumentFailureMapper.kt` [NEW]: maps storage/paging/cancellation/version failures into typed state without swallowing CancellationException.
- `PagedDocumentMetrics.kt` [NEW]: page latency, request count, stale completion, cache stats, pin and prefetch counters.

### Scheduling
- `PageDemand.kt` [NEW]: VISIBLE / NEAR_VIEWPORT / BACKGROUND demand with range, priority and generation.
- `PageRequestDeduplicator.kt` [NEW]: single-flight request coalescing keyed by complete page identity.
- `PagePrefetchScheduler.kt` [NEW]: bounded priority queue, semaphore, byte reservation, direction-aware cancellation.
- `PagePrefetchPolicy.kt` [NEW]: scroll velocity/direction, viewport distance and user interaction priority rules.
- `PageWorkRegistry.kt` [NEW]: cancellation and lifecycle registry for in-flight requests.

### Large text / virtual access
- `PagedTextWindow.kt` [NEW]: immutable result envelope with actual byte range, version, completeness and continuation.
- `PagedTextContinuation.kt` [NEW]: safe next-byte offset and request token; rejects non-progress.
- `PagedDocumentAccess.kt` [NEW]: facade for bounded reads, line segment reads and snapshot-scoped traversal; no full-file read API.
- `LongLineWindowPlanner.kt` [NEW]: bounded segment planning for a logical line larger than one page.
- `CrossPageCarryState.kt` [NEW]: decoder/CRLF/surrogate/search/parser boundary carry state with bounded payload.
- `PagedRangeResolver.kt` [NEW]: resolves byte ranges to page demand using document-paging index.

### Integration adapters
- `DocumentChangeInvalidationAdapter.kt` [NEW]: committed version changes invalidate old cache generation and page work.
- `ViewportPageDemandAdapter.kt` [NEW]: editor-viewport visible range/overscan -> page demand.
- `PagedSnapshotReadAdapter.kt` [NEW]: snapshot-safe bounded reads; guarantees close in cancellation/failure paths.
- `PagedDocumentDiagnostics.kt` [NEW]: structured reason codes for stale pages, budget pressure, short reads and provider errors.

## 3. Test source map

- `PagedDocumentStateMachineTest.kt` [EXISTING TEST SOURCE]: legal transitions, generation fencing, monotonic version and terminal close.
- `PagedDocumentEngineLifecycleTest.kt` [TEST]: attach/detach/close, replacement, snapshot ownership and idempotent cleanup.
- `PagedDocumentEngineConcurrencyTest.kt` [TEST]: simultaneous requests, close/read race, stale completion and callback ordering.
- `PagedDocumentWindowControllerTest.kt` [TEST]: partial window, continuation, exact range continuity, no overlap/gap.
- `PageRequestDeduplicatorTest.kt` [TEST]: identical requests share work; cancellation reference counts.
- `PagePrefetchSchedulerTest.kt` [TEST]: priority, bounded concurrency, byte reservation, starvation and cancellation.
- `PagedRangeResolverTest.kt` [TEST]: sparse checkpoint lookup and Long offsets.
- `LongLineWindowPlannerTest.kt` [TEST]: multi-megabyte single line, random column seek and no full-line materialization.
- `CrossPageCarryStateTest.kt` [TEST]: UTF-8 scalar, surrogate pair, CRLF, grapheme and parser continuation boundaries.
- `PagedSnapshotReadAdapterTest.kt` [TEST]: snapshot lease close on success/failure/cancellation.
- `PagedDocumentEngineIntegrationTest.kt` [INTEGRATION TEST]: real Piece Tree snapshot + DocumentFragmentServer + document version changes.
- `PagedDocument100MiBStressTest.kt` [STRESS TEST]: sequential/random page access, edits, undo/redo and bounded cache.
- `PagedDocumentMemoryBudgetTest.kt` [INSTRUMENTED TEST]: heap/PSS/native/cache/source backing budgets on device.
- `PagedDocumentRoundTripTest.kt` [INTEGRATION TEST]: byte-for-byte output with encoding/BOM/EOL/final-newline/opaque-byte policies.

## 4. Ownership and migration map

| Existing file | Current owner | Target action |
|---|---|---|
| `document-paging/PieceTreePageCache.kt` | document-paging | REFACTOR / RETIRE after unified fragment cache path is active; do not run a second cache authority |
| `document-storage/PieceTreeDocumentFragmentServer.kt` | document-storage | MOVE to document-paging after PieceTreeEditorDocument migration removes storage -> paging dependency inversion |
| `document-storage/PieceTreeEditorDocument.kt` | document-storage | MOVE to document-model; owner migration is prerequisite for fragment server move |
| `document-storage/PieceTreeDocumentSnapshot.kt` | document-storage | EXISTING; strengthen retained-root lease and close race |
| `document-storage/PieceTreeUtf8CoordinateIndex.kt` | document-storage | EXISTING/REFACTOR; source of storage coordinate truth until page index is fully versioned |

## 5. File creation rule

Create a planned file only when its contract, ownership, cancellation behavior, version identity, memory budget and test cases are clear. Do not create empty placeholder classes to satisfy the map. Each source increment must include the corresponding tests or explicitly explain why the behavior is covered by an existing integration suite.


### Prefetch production increment — 2026-12-14

- `PagePrefetchDemand.kt` [NEW SOURCE]: bounded demand contract fenced by DocumentId, DocumentVersion and generation; validates unique indices and priority order.
- `PagePrefetchPolicy.kt` [NEW SOURCE]: directional bounded page selection with neutral alternation and end-of-document clamping.
- `PagePrefetchScheduler.kt` [NEW SOURCE]: concurrency-bounded coroutine loading, keyed in-flight deferred sharing, generation cancellation entrypoint and terminal close admission.
- Follow-up must connect scheduler into the real viewport/PDE lifecycle and prove cancellation/refcount/byte-budget behavior. Not yet WIRED or BUILD verified.


### PDE-4 viewport demand and byte admission continuation — 2026-12-14

Implemented in the existing `:editor-core:document-paging` owner (not a new Gradle project):

- `document/paging/PageLoadReservation.kt` [SOURCE] — idempotent transient decoded-memory reservation.
- `document/paging/PageLoadByteBudget.kt` [SOURCE] — FIFO weighted reservation queue, cancellation cleanup, terminal close and counters.
- `document/paging/ViewportPageDemandAdapter.kt` [SOURCE] — maps measured viewport byte range to page identities; excludes visible pages from prefetch.
- `document/paging/PagePrefetchDemandController.kt` [SOURCE] — latest-demand session job ownership and generation replacement.
- `document/paging/PagePrefetchCacheCoordinator.kt` [SOURCE MODIFIED] — reserves conservative decoded heap before snapshot read and releases after cache admission/failure/cancellation.

JVM TEST SOURCE:
- `PageLoadByteBudgetTest.kt`
- `ViewportPageDemandAdapterTest.kt`
- `PagePrefetchDemandControllerTest.kt`

Status: SOURCE / TEST SOURCE only. This does not mark `PagedDocumentEngine` fully orchestrated or WIRED. Actual Compose viewport callback, EditorDocument attach/detach/change subscription, active visible-window lease publication, cache migration and exact-head CI remain open.


Hard bounds: `PageLoadByteBudget` exposes a configurable maximum queued reservation count (default 1,024); `PagePrefetchPolicy` enforces `MAXIMUM_PREFETCH_PAGES = 4096`. These guards are source-level; runtime tuning must be based on memory/performance traces.

`PagePrefetchDemandController` replacement ordering is race-hardened: cancel prior Job before starting replacement, then join before executing. `PagePrefetchDemandControllerTest.rapidlySupersededLazyDemandCannotLeaveOlderJobRunning` covers back-to-back generation replacement.
