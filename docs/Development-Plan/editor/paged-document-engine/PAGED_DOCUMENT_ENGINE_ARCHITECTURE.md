# Paged Document Engine — Architecture, Data Structures and Algorithms

> Status: SPEC + initial SOURCE. This specification defines the production architecture for `:editor-core:paged-document-engine`.
> Scope: bounded, versioned page-window orchestration for the single logical document model. It is not a second text store and does not replace Piece Tree.

## 1. Purpose and non-goals

Paged Document Engine (PDE) coordinates how consumers obtain, retain, prefetch, invalidate and release bounded text windows from a large logical document. It exists above the existing `:document-paging` cache primitives and below editor viewport/layout/search/parser consumers.

Primary goals:

- Edit and inspect a complete 100 MiB text document without requiring a full-document `String`, `CharArray` or `ByteArray` in the editor presentation path.
- Preserve one continuous document identity and monotonically versioned content across every page.
- Expose 64-bit global UTF-8 byte offsets and ranges; convert to Piece Tree UTF-16 offsets only through version-bound storage adapters.
- Make page boundaries transparent to editing, search, parsing, line navigation, selection, undo/redo and save.
- Bound decoded page-window memory, cache memory, prefetch concurrency and in-flight work.
- Fence stale asynchronous completions after edits, reload, detach, close or document replacement.
- Preserve byte/encoding/EOL metadata through document-io; paging must not silently normalize source text.

Non-goals:

- PDE is not another Piece Tree, Rope, gap buffer, document model or independent history stack.
- A page is not a document, line, token, grapheme, edit transaction or parser unit.
- PDE does not own file descriptors, SAF permissions, encoding conversion or atomic save.
- PDE does not perform Compose layout, glyph shaping, syntax parsing, semantic analysis or UI rendering.
- PDE does not promise support beyond the underlying storage provider's addressable capacity. The public contract uses Long; current Piece Tree internals still impose Int UTF-16 limits.

## 2. Module boundary and dependency direction

### Runtime layers

```text
editor-compose / editor-rendering / editor-layout / editor-viewport
                         |
                 Paged Document Engine
          session state / windows / prefetch / fencing
                         |
                 document-paging
       page index / fragment cache / leases / eviction
                         |
                  document-model
     EditorDocument owner / transactions / versions / dirty state
                         |
                 document-storage
        authoritative Piece Tree / immutable snapshots
                         |
              document-io / source provider
       streaming decode / backing source / byte metadata
```

Allowed dependency direction:

- PDE -> editor-api, document-model, document-paging, coroutines.
- document-paging -> editor-api and document-storage.
- document-model -> editor-api and document-storage (plus paging only when owner migration requires it).
- document-storage must not depend on PDE, Compose, editor-layout or UI.
- document-io provides loading/saving/source capabilities; PDE may coordinate requests but does not own streams.
- editor-layout and editor-viewport consume page windows and metadata; they do not own or mutate page cache internals.

### Existing implementation reconciliation

- `document-paging/PieceTreePageCache.kt` is a legacy UTF-16-offset LRU implementation over a mutable storage adapter. It is not the target 64-bit public paging contract and must not become a second authoritative cache.
- `document-storage/PieceTreeDocumentFragmentServer.kt` currently implements the public versioned fragment/lease API. The source map already assigns its future owner to `:document-paging`. Migration must happen only after `PieceTreeEditorDocument` no longer depends on the storage-owned class; no duplicate active fragment cache is permitted.
- PDE consumes the `DocumentFragmentServer` contract. It does not duplicate cache entries or reimplement LRU.
- The existing Piece Tree remains the only text authority. The future low-residency backing-source work belongs in storage + document-io, not in PDE.

## 3. Logical document and page model

### Identity tuple

Every asynchronous operation and retained page is bound to:

`(DocumentId, DocumentVersion, engineGeneration, pageRange, policyRevision)`

Where:

- `DocumentId` identifies the logical document.
- `DocumentVersion` identifies the exact immutable text snapshot.
- `engineGeneration` fences attach/detach/reload/close races even if a replacement document reuses a numeric version.
- `pageRange` is a global UTF-8 byte range, not a page-local UTF-16 index.
- `policyRevision` identifies the page sizing/decoding policy under which the result was produced.

### Page descriptor

Planned descriptor fields:

- document ID and document version;
- monotonically assigned page sequence/index within one index generation;
- requested and actual global byte ranges;
- first/last logical line metadata when known;
- safe UTF-8 start/end boundary flags;
- EOL continuation metadata for CRLF split candidates;
- content completeness and continuation token;
- decoded UTF-16 payload length and estimated retained bytes;
- pin count, last access sequence and cache generation;
- source/snapshot identity (never a mutable document reference).

A descriptor is metadata. Text payload ownership remains with a fragment/page lease.

### Page/window semantics

A window is a contiguous prefix of a requested byte range. A successful non-empty read must advance at least one complete Unicode scalar. The returned range must:

1. begin exactly at the requested global byte offset;
2. end at a valid UTF-8 scalar boundary;
3. never split CRLF when the API contract treats the terminator as an indivisible coordinate boundary;
4. remain inside the requested range and snapshot length;
5. carry the exact snapshot version.

A partial window is not a failure: it is a bounded prefix with `isComplete=false`. The caller continues from `actualRange.end` using the same snapshot/version or explicitly restarts after a version change.

Empty document behavior is represented by an empty document snapshot and a zero-length window; a non-empty request must never return an empty successful fragment.

## 4. Virtual paging mechanism

### 4.1 Two separate concepts

1. **Logical storage:** Piece Tree remains authoritative and contains the complete editable document state, including original content references and edit-buffer pieces.
2. **Resident page windows:** PDE/document-paging keep only bounded decoded windows needed by visible viewport, nearby prefetch, parser/search consumers and active leases.

The virtual mechanism is not a collection of independent editable page buffers. Every window is a view into one document version. Edits are global transactions and can span any number of page windows.

### 4.2 Low-residency source evolution

The current Piece Tree adapter streams input into its builder but does not yet prove that all original text is backed by a random-access disk source with bounded resident memory. Therefore the 100 MiB memory target is not considered achieved merely by adding PDE.

The planned low-residency storage path is:

1. `document-io` reads the provider stream in bounded chunks.
2. If the provider is non-seekable, spool exact source bytes to an app-private temporary backing file while computing a content fingerprint. Preserve the original file unchanged.
3. Decoder records charset, BOM, malformed-byte policy, EOL distribution and final-newline metadata. Opaque invalid-byte spans are retained when the selected policy requires lossless round-trip.
4. `document-storage` creates an original-source piece provider whose pieces reference immutable byte/decoded chunk ranges plus an append-only edit buffer. It must not eagerly concatenate the full file.
5. Piece Tree snapshots retain immutable root + source generation leases. A page read resolves only the requested source slices.
6. Compaction rewrites unreachable edit pieces into a new backing generation off the UI thread, then atomically swaps roots only after all leases to the old generation are safe.
7. `document-paging` caches decoded windows; PDE coordinates visible, prefetch and consumer demand.

This is a planned storage evolution, not a claim about the current Piece Tree implementation. Until source-backed pieces and byte-preserving I/O are implemented and measured, report resident-memory acceptance as NOT VERIFIED.

### 4.3 No silent page stitching

A consumer may stitch adjacent fragment strings only within a bounded request budget. Never join every page to create a whole-document string. If a consumer needs a large result (e.g. export, search output), it must stream or return bounded result batches.

## 5. Data structures

### 5.1 Global page index

`DocumentPageIndex` (planned in document-paging):

- sparse checkpoints keyed by global UTF-8 byte offset and logical line number;
- 64-bit byte lengths and page starts;
- per-checkpoint cumulative EOL byte counts;
- optional source chunk mapping;
- binary search for nearest checkpoint, followed by bounded scan;
- version and index-generation binding.

The index does not store every character offset. It must avoid O(document-size) object-per-line allocation for multi-million-line documents. Use primitive arrays or compact packed records where profiling supports them.

### 5.2 Cache key

`PageCacheKey = (DocumentId, DocumentVersion, startByte, requestedByteBudget, policyRevision)`

The cache key must not use page index alone: a range can be requested with different budgets and page alignment policies. Document identity prevents cross-document aliasing; version prevents stale text reuse.

### 5.3 Cache entry and lease

- Cache entry stores immutable fragment payload, exact byte range, estimated retained bytes, pin count and invalidation flag.
- Lease increments pin count before publication and decrements exactly once on close.
- Pinned entries cannot be evicted.
- Invalidation marks pinned entries stale; they remain readable only through existing leases and are removed after the last pin closes.
- Lease close is idempotent and thread-safe.
- A closed server rejects new operations, cancels prefetch and keeps already-issued lease payload valid until lease close.

### 5.4 Budget model

Separate budgets; do not combine unrelated allocations into one opaque number:

| Budget | Owner | Accounting |
|---|---|---|
| Decoded page payload | document-paging | UTF-16 payload bytes, conservatively 2 bytes/code unit |
| Page metadata/index | document-paging | primitive arrays + descriptor metadata |
| Active lease pins | document-paging | pinned bytes/count, not evictable |
| Prefetch in-flight | PDE/document-paging | request count + reserved expected bytes |
| Layout windows | editor-layout | measured text/glyph/visual-row allocations |
| Parser/query windows | editor-treesitter/editor-language-ats | native tree/query/capture allocations |
| Search results/index | editor-search | index and result budget |
| Original source backing | document-io/document-storage | disk bytes and open source handles |
| Edit buffer/history | document-storage/document-model | edit payload + retained slice bytes |

Cache budget is not a document size limit. A document larger than resident cache remains logically complete and is accessed by bounded reads.

### 5.5 Long-line index

A logical line may exceed page size. `LongLineSegmentIndex` records sparse byte/UTF-16 segment checkpoints within a line:

- line ID = document version + logical line number;
- segment start/end byte offsets;
- local UTF-16 start/end offsets;
- grapheme-safe and parser-safe continuation hints when available;
- no full-line concatenation.

Line length, display width and visual-row count are different quantities. Layout owns grapheme, BiDi, tab, shaping and visual-row calculations. PDE supplies bounded text windows and global offsets.

## 6. Algorithms

### 6.1 Resolve page start

Given global byte offset (b):

1. Validate (0 \le b \le snapshot.byteLength).
2. Binary-search the sparse page/line checkpoint index: O(log C).
3. Read bounded adjacent chunks from the immutable snapshot.
4. Resolve the nearest legal UTF-8 scalar boundary using the snapshot coordinate adapter.
5. If the candidate falls inside CRLF, advance/retreat according to the requested boundary policy; never invent an offset.
6. Return a page descriptor bound to the snapshot version.

Target complexity: O(log C + S), where C is checkpoint count and S is the bounded scan window. A page lookup must not scan from byte zero.

### 6.2 Read contiguous window

1. Clamp requested byte budget to policy maximum.
2. Read at most one page-sized chunk at a time.
3. Verify document ID/version and exact contiguous start.
4. Verify forward progress and scalar-safe actual end.
5. Append fragment metadata to the result; do not concatenate payload beyond the configured window budget.
6. Stop at requested end, max budget, cancellation or stale generation.
7. Return complete only if the requested end is reached.

### 6.3 LRU eviction

Use access-ordered map for O(1) hit promotion and O(1) oldest candidate selection. Eviction scans past pinned entries; it must not remove a pinned entry. If every cached entry is pinned, cache may temporarily exceed target budget and must report over-budget bytes rather than violating leases.

Future evaluation may use segmented LRU / 2Q to protect sequential viewport scans from evicting frequently reused visible pages. Do not add multiple policies until traces show a measurable improvement.

### 6.4 Prefetch scheduler

- Priority classes: VISIBLE > NEAR_VIEWPORT > BACKGROUND.
- Deduplicate by cache key + engine generation.
- Bound concurrent reads with a semaphore.
- Reserve an expected byte budget before dispatch.
- Cancel obsolete work when direction changes, viewport jumps, document version changes, session detaches or engine closes.
- A prefetch completion may populate cache only if its document/version/generation/cache generation still matches.
- Prefetch never pins pages after its temporary lease closes.

### 6.5 Invalidation

On committed edit version V:

- invalidate entries for the same DocumentId older than V;
- mark active old-version leases stale for future requests, but do not invalidate their already returned immutable content;
- reject async completion from old version or old engine generation;
- retain unaffected index checkpoints only when the index implementation can prove correct transform; otherwise rebuild lazily;
- do not mutate cached strings in place.

### 6.6 Cross-page processing

Search, parser and line scanners consume windows with overlap/carry state:

- UTF-8 decoder carry: at most 3 trailing bytes for a UTF-8 scalar when reading raw bytes.
- UTF-16 surrogate carry: one trailing high surrogate when reading decoded UTF-16 chunks.
- CRLF carry: one trailing CR when line-ending classification needs the next chunk.
- Regex/search carry: provider-defined maximum look-behind/overlap; unbounded regex must be rejected or run under explicit time/step/result budgets.
- Tree-sitter: use byte ranges and edit-adjusted tree coordinates; never treat page end as syntax end.
- Long lines: maintain rolling state and bounded segment windows; do not materialize the entire line.

## 7. Page state machine

The initial production state model is implemented in `PagedDocumentEngineState.kt`; legal transitions are guarded by `PagedDocumentStateMachine.kt`.

```mermaid
stateDiagram-v2
  [*] --> Detached
  Detached --> Attaching: beginAttach
  Attaching --> Ready: snapshot accepted
  Attaching --> Failed: attach failure
  Ready --> Loading: beginWindowRead
  Loading --> Ready: matching version / valid range
  Loading --> Stale: version mismatch
  Ready --> Stale: committed document change
  Stale --> Attaching: rebind latest snapshot
  Loading --> Failed: read failure
  Ready --> Detached: detach
  Stale --> Detached: detach
  Failed --> Attaching: retry / replacement
  Failed --> Detached: detach
  Detached --> Closed: close
  Attaching --> Closed: close
  Ready --> Closed: close
  Loading --> Closed: close
  Stale --> Closed: close
  Failed --> Closed: close
```

State invariants:

- Every attach/detach/close advances an engine generation.
- An async completion is accepted only for the active generation and requested version.
- A non-empty page read must return a non-empty contiguous prefix.
- `Ready` retains document byte length and line count across page reads.
- A newer document version invalidates the visible window; it does not mutate the old lease payload.
- `Closed` is terminal and idempotent.
- State machine never stores page text or cache entries.

## 8. Failure and cancellation semantics

| Condition | Required behavior |
|---|---|
| Document closes during read | close snapshot/lease; transition to Failed or Detached according to owner lifecycle |
| Version changes during read | discard completion, invalidate stale cache, expose Stale |
| Engine reattaches | generation increments; old completion ignored |
| Request cancelled | propagate CancellationException; release temporary snapshot/lease in finally |
| Cache over budget but pinned | report over-budget state; defer eviction |
| Provider short read | continue only with forward progress; otherwise fail explicitly |
| Invalid UTF-8/opaque bytes | defer to document-io policy; never silently drop bytes |
| Snapshot closed | reject read; do not silently reacquire another version |
| Engine close | stop admission, cancel owned jobs, close active leases/subscriptions, release owned server according to explicit ownership contract |

## 9. Performance and memory acceptance

Test datasets: 1 MiB, 10 MiB, 100 MiB; millions of short lines; one very long line; no-newline text; dense CRLF; mixed Unicode; repeated emoji/combining sequences; large edit buffers.

Measure by exact commit SHA, device, Android version, dataset hash and warm/cold state:

- time to first bounded page;
- sequential scroll throughput and p50/p95/p99 page latency;
- random page seek latency;
- cache hit/miss/eviction/pinned-over-budget;
- prefetch usefulness and wasted bytes;
- Java heap, native heap, PSS/RSS and backing-file bytes;
- allocation rate, GC pause and UI frame time;
- edit/undo/redo/save correctness across page boundaries.

Hard correctness gates:

- no missing/duplicated/reordered bytes on round-trip;
- no stale page presented as current;
- no page boundary changes document semantics;
- no unbounded cache growth;
- no full-document materialization in the large-file path;
- all pinned resources released after final lease close;
- all async completions fenced by document version and engine generation.

## 10. Current implementation status

| Component | Status |
|---|---|
| PagedDocumentEngineState | SOURCE |
| PagedDocumentStateMachine | SOURCE |
| PagedDocumentStateMachineTest | TEST SOURCE |
| document-paging legacy PieceTreePageCache | EXISTING / REFACTOR |
| DocumentFragmentServer | EXISTING in document-storage; MOVE planned to document-paging |
| Global Long byte page index | SPEC |
| Unified page lease/cache/prefetch runtime | PARTIAL; source-map migration required |
| PagedDocumentEngine request orchestration | SPEC; next implementation increment |
| Backing-source Piece Tree / low-residency original store | SPEC |
| 100 MiB bounded-memory acceptance | NOT VERIFIED |

Do not mark the engine WIRED, BUILD, UNIT_TEST, DEVICE or PERF based on the state-machine source alone.


### 6.4.1 In-flight decoded-memory reservation

The scheduler's concurrency semaphore and the page cache's resident-byte budget do not bound the transient decode working set by themselves. Before a page snapshot read, `PagePrefetchCacheCoordinator` reserves a conservative upper bound of `2 × descriptor.byteRange.length` bytes, matching the current decoded UTF-16 payload accounting rule. The reservation remains held through page validation and cache admission, then closes in `finally`; cancellation, snapshot acquisition failure, short read and cache rejection must release it.

`PageLoadByteBudget` uses FIFO weighted admission, rejects any single reservation larger than its capacity, and bounds queued waiters (default 1,024). A demand is separately capped at 4,096 page identities. The transient reservation is not a cache pin and does not replace the resident cache budget. Runtime capacities require device measurements; these source defaults are safety ceilings, not performance claims.
