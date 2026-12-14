# Paged Document Engine — Test Process and Test Source File Map

## 1. Test pyramid

1. Pure unit tests: state transitions, range continuity, page-key identity, request deduplication and policy validation.
2. Storage integration tests: immutable Piece Tree snapshots, DocumentFragmentServer leases, page invalidation and snapshot close.
3. Concurrency/fault tests: edit during read, close during read, cancellation, prefetch invalidation, provider short read, stale generation.
4. Large-file stress tests: 1 MiB / 10 MiB / 100 MiB, millions of lines and multi-megabyte logical lines.
5. Android instrumented tests: heap/PSS/native memory, GC, frame time, scroll/seek and process lifecycle.
6. Performance qualification: repeatable cold/warm traces and raw artifacts.

## 2. Test source map

| Test file | Test class | Required assertions |
|---|---|---|
| `PagedDocumentStateMachineTest.kt` | PagedDocumentStateMachineTest | legal transition, generation fencing, version invalidation, partial-prefix progress, empty-document window, edit-during-read fencing, retained document metrics, terminal close |
| `PagedDocumentEngineLifecycleTest.kt` | PagedDocumentEngineLifecycleTest | snapshot/lease ownership, attach replacement, detach, close idempotence |
| `PagedDocumentEngineConcurrencyTest.kt` | PagedDocumentEngineConcurrencyTest | request race, stale callback, close/read, exactly-once release |
| `PagedDocumentWindowControllerTest.kt` | PagedDocumentWindowControllerTest | contiguous prefix, continuation offset, complete flag, no duplicate/missing byte |
| `PageRequestDeduplicatorTest.kt` | PageRequestDeduplicatorTest | same key coalesces; different version/generation never coalesces |
| `PagePrefetchSchedulerTest.kt` | PagePrefetchSchedulerTest | max concurrency, priority, cancellation, bounded queue |
| `PagedRangeResolverTest.kt` | PagedRangeResolverTest | Long offset, sparse binary search, EOF, invalid boundary |
| `LongLineWindowPlannerTest.kt` | LongLineWindowPlannerTest | no full-line allocation, stable random access, line segment continuity |
| `CrossPageCarryStateTest.kt` | CrossPageCarryStateTest | UTF-8 1–4 byte scalar, UTF-16 surrogate, CRLF, combining/ZWJ and token continuation |
| `PagedSnapshotReadAdapterTest.kt` | PagedSnapshotReadAdapterTest | lease release on success, exception and cancellation |
| `PagedDocumentEngineIntegrationTest.kt` | PagedDocumentEngineIntegrationTest | real document, fragment server, committed edit and stale window |
| `PagedDocument100MiBStressTest.kt` | PagedDocument100MiBStressTest | 100 MiB full-file edit/search/save via bounded windows, no full materialization |
| `PagedDocumentMemoryBudgetTest.kt` | PagedDocumentMemoryBudgetTest | decoded page/cache budget, pinned-over-budget behavior, process memory |
| `PagedDocumentRoundTripTest.kt` | PagedDocumentRoundTripTest | byte-for-byte preservation across encoding/BOM/EOL/final newline and explicit invalid-byte policy |

## 3. Required fixtures

- ASCII file with millions of short lines.
- UTF-8 multilingual text with 2/3/4-byte scalars at every page boundary.
- UTF-16 source with BOM and surrogate pair at chunk boundary.
- LF, CRLF, CR and mixed EOL files.
- Empty file, one-byte file, no-final-newline and final-newline files.
- 10 MiB single-line file.
- Sparse and dense edit histories with undo/redo and redo-branch replacement.
- Large file with invalid byte sequences and explicit strict/opaque/replacement policies.
- Random edit scripts with deterministic seeds and reference-model byte comparison.

## 4. Property and fault-injection rules

- Generate random valid Unicode strings and random page sizes; concatenated pages must equal the source byte sequence exactly.
- Randomly insert CR/LF pairs and verify no legal page coordinate splits the pair where the contract forbids it.
- Randomly edit at page edges, undo and redo; snapshots must preserve their original version content.
- Randomly interleave attach, page read, edit, invalidate, detach and close; no stale generation may publish Ready.
- Inject cancellation after snapshot acquisition, during each fragment read and before lease publication.
- Inject short reads, I/O exceptions, source revocation, disk full and truncated spool files.
- Every failure path asserts active lease/pin/in-flight counters return to baseline.

## 5. CI and device commands

Required Gradle tasks after source implementation:

```bash
./gradlew \
  :editor-core:editor-api:testDebugUnitTest \
  :editor-core:document-storage:testDebugUnitTest \
  :editor-core:document-model:testDebugUnitTest \
  :editor-core:document-paging:testDebugUnitTest \
  :editor-core:paged-document-engine:testDebugUnitTest
```

Compile gate:

```bash
./gradlew \
  :editor-core:editor-api:compileDebugKotlin \
  :editor-core:document-model:compileDebugKotlin \
  :editor-core:document-paging:compileDebugKotlin \
  :editor-core:paged-document-engine:compileDebugKotlin
```

Instrumented/performance tasks must run on explicit devices and publish:
- exact commit SHA and APK/test APK;
- Android build fingerprint and API level;
- dataset generator version and SHA-256;
- before/after heap, PSS/RSS and native allocations;
- page latency distributions, cache/prefetch counters and frame metrics;
- raw test output and pass/fail thresholds.

CI unit tests do not establish device memory/performance acceptance. Never mark the 100 MiB goal PERF or DEVICE without the artifacts above.


### Prefetch tests added — 2026-12-14

- `PagePrefetchDemandTest.kt`: bounded ordered request acceptance; duplicates, wrong priority order and over-budget list rejection.
- `PagePrefetchPolicyTest.kt`: forward/backward/neutral priority, edges and empty/out-of-range demand.
- `PagePrefetchSchedulerTest.kt`: bounded concurrent loader count.

These are test sources only; exact-head UNIT_TEST remains unverified.


### PDE-4 viewport-demand and load-budget regression sources

- `PageLoadByteBudgetTest.kt`: weighted FIFO admission, exact reservation accounting, idempotent release, cancellation of queued requests, oversized request and terminal close.
- `ViewportPageDemandAdapterTest.kt`: visible page exclusion, half-open range behavior, EOF anchoring, empty-document behavior and out-of-extent rejection.
- `PagePrefetchDemandControllerTest.kt`: latest-generation replacement, monotonic generation enforcement, cancellation of owned work and preservation of caller-scope ownership.

These are test sources only; BUILD / UNIT_TEST / INTEGRATION remain unverified until exact-head workflows complete.


Additional hard-bound coverage: `PageLoadByteBudgetTest.reservationQueueHasAHardCapacity` verifies queue saturation rejection; `PagePrefetchPolicyTest.prefetchWindowHasAHardMaximum` verifies the per-demand page-count cap.

`PagePrefetchDemandControllerTest.rapidlySupersededLazyDemandCannotLeaveOlderJobRunning`: first demand is already active, intermediate lazy demand is superseded before dispatch, and latest demand must execute without leaving the first job active.
