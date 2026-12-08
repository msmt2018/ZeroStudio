> **DEPRECATED / 已废弃：历史资料，不适用于新编辑器。**  
> 本目录 `editor/` 下的旧模块源码、架构说明、模块划分、迁移方案和示例代码均不再作为 ZeroStudio 新编辑器的实现依据。禁止将本目录中任何模块源码迁移、复制、改名或包装到新编辑器。新架构从零开发，要求见 [新编辑器架构与开发要求](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md) 和 [Compose BaseActivity 开发规范](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md)。以下正文仅保留作历史记录，不能覆盖上述新规范。

---

# Editor Architecture Implementation Plan

## 1. Delivery rules

Keep the existing ZeroStudio editor usable during migration. Audit current APIs and callers before changing module boundaries. Do not combine the document-engine rewrite with unrelated UI redesigns.

## 2. Phased implementation

### Phase A — Repository and candidate audit
Map modules, APIs, callers and dependencies. Find every whole-document String/CharArray/ByteArray materialization. Trace open/edit/undo/search/syntax/LSP/save. Review Sora integration and any X Editor code considered for adaptation. Verify license, attribution and dependency provenance.

Exit: architecture map, baseline benchmark, risk register and license inventory.

### Phase B — Document contract
Define document version, 64-bit offsets, line/column conversions, snapshots, transactions, streaming iteration and encoding metadata.

Exit: API tests prove conversion and transaction semantics without Android UI dependencies.

### Phase C — Piece Tree correctness
Implement/adapt Original and Add stores, balanced nodes, aggregate summaries, split/replace/coalesce, line lookup and copy-on-write snapshots.

Exit: randomized differential tests against a simple reference model pass; content and summaries remain correct after long edit sequences.

### Phase D — Paging and cache
Add Page Index, sparse line checkpoints, bounded decoded-page cache, pinning, prefetch and eviction.

Exit: cross-page edits and line navigation pass; cache remains bounded under long scroll and direction changes.

### Phase E — Editor integration
Connect viewport/layout/input to the document facade. Remove whole-file materialization from rendering, selection, scrolling and edit paths.

Exit: typing, selection, clipboard, IME composition, cursor movement, wrapping and folding work on large documents.

### Phase F — Language pipeline
Integrate Tree-sitter/TSH, highlighting, LSP sync and search using versioned snapshots, cancellation and global ranges.

Exit: rapid edits cannot display stale tokens/diagnostics; parsing/search never block the UI thread.

### Phase G — Streaming I/O
Implement load/save, BOM/encoding/EOL preservation, temporary output and provider-specific replacement behavior.

Exit: byte-roundtrip, cancellation, short-write, permission-loss and external-modification tests pass.

### Phase H — 100 MiB acceptance
Run stress, performance, memory and soak tests on representative low/mid/high Android devices. Tune page size, cache budgets, piece chunk size and prefetch.

Exit: no OOM/ANR; memory remains within declared device-class budgets; latency/throughput thresholds are measured and documented.

## 3. Required automated tests

- Randomized edits against a reference implementation.
- Tree aggregate invariants after every mutation.
- Byte/UTF-16/line mapping round trips.
- UTF-8 and CRLF page-boundary tests.
- Empty, trailing-line and very-long-line tests.
- Snapshot consistency during concurrent edits.
- Undo/redo transaction and history-budget tests.
- Streaming save byte-for-byte round trip.
- Save cancellation, short write, permission loss and external modification.
- Literal/regex search across pages.
- Incremental parser changed-range and stale-version tests.
- Cache budget, eviction and pinned-page pressure tests.

## 4. Performance instrumentation

| Metric | Purpose |
| --- | --- |
| First-content latency | Time to first rendered text |
| Time-to-interactive | Time until input is accepted |
| Page-load latency | Uncached page load/decode cost |
| Cache hit ratio | Useful hits divided by page requests |
| Scroll frame time | p50/p95/p99 frame duration |
| Edit latency | Input to committed transaction |
| Line lookup latency | Logical line to global offset |
| Search throughput | Bytes scanned per second |
| Save throughput | Bytes written per second |
| Peak RSS | Process resident memory |
| Java/native heap | Runtime/native memory split |
| Allocation and GC | Allocation pressure and pauses |
| Parser lag | Current version minus parsed version |
| Snapshot retention | Old roots/chunks retained by readers |

Benchmark cold and warm cache separately. Record device, Android version, fixture, cache state and measurement method.

## 5. Decisions to resolve with implementation evidence

- Which encodings beyond UTF-8 are editable versus read-only?
- How are invalid byte sequences represented and preserved?
- What exact memory budgets apply to low-memory devices?
- Which regex engine supports correct streaming semantics for supported constructs?
- Which SAF providers support atomic replacement/rename?
- What maximum line length and wrap complexity are supported?
- Which existing Sora integration pieces can be reused without retaining an incompatible text model?
