> **DEPRECATED / 已废弃：历史资料，不适用于新编辑器。**  
> 本目录 `editor/` 下的旧模块源码、架构说明、模块划分、迁移方案和示例代码均不再作为 ZeroStudio 新编辑器的实现依据。禁止将本目录中任何模块源码迁移、复制、改名或包装到新编辑器。新架构从零开发，要求见 [新编辑器架构与开发要求](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md) 和 [Compose BaseActivity 开发规范](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md)。以下正文仅保留作历史记录，不能覆盖上述新规范。

---

# Paged Document Engine: Architecture, Data Structures and Algorithms

## 1. Architecture

The selected design is **Chunked Piece Tree + Page Index + Windowed Buffer Cache + Versioned Snapshot + Streaming I/O**.

A page is a cache window into one continuous document, not an independent text file. Global offsets, edit history and parser state remain document-wide.

~~~text
InputStream / SAF
      |
Bounded streaming reader + format detection
      |
Immutable Original Store ---- Append-only Add Store
                \             /
                 Chunked Piece Tree
                         |
              B/B+ tree aggregate summaries
                         |
                   Global Page Index
                         |
            Windowed decoded-page cache
                         |
       Viewport / search / parser / LSP / save
~~~

## 2. Piece Tree storage

Maintain:
- Original Store: immutable source bytes or immutable source chunks.
- Add Store: append-only chunks containing inserted/replacement bytes.
- Piece descriptor: store id, chunk id, start offset and byte length.
- Piece Tree: balanced B-tree/B+ tree whose leaves reference pieces and whose internal nodes aggregate metrics.

An edit splits pieces at boundaries, appends inserted bytes to Add Store, replaces the affected range with new descriptors and coalesces adjacent compatible pieces. Deletion removes references rather than shifting the rest of the file.

Avoid one object per character or tiny insertion. Use compact leaf arrays and batch/coalesce edits.

### 2.1 Tree summaries

Candidate subtree aggregates:
- byte length;
- UTF-16 code-unit length, where known or derivable;
- Unicode scalar count if needed;
- line-break count and line-ending boundary state;
- first/last line fragment metadata;
- maximum line length or chunk/page count only if justified by measured queries.

These summaries let the tree skip unaffected subtrees during offset and line lookup. Expensive metadata may be computed lazily.

### 2.2 Complexity targets

For balanced fanout B and P pieces:
- offset lookup: O(log_B P);
- range replacement: O(log_B P + K), K = affected pieces;
- append inserted data: amortized O(1) per chunk allocation plus tree update;
- line lookup: O(log_B P) plus bounded local scan;
- sequential save/traversal: O(P + N), N = emitted bytes.

Actual constants depend on fragmentation, node layout and summary maintenance.

## 3. Chunking, pages and line index

Keep three concepts separate:
- Storage chunk: immutable/append-only byte allocation.
- Logical page: bounded global document range used for loading/indexing/caching.
- Viewport window: current visible pages plus nearby prefetched pages.

Initial page target is 1–4 MiB. Tune using device benchmarks. Pages may have variable lengths because a logical line can exceed nominal page size. A long line can be represented by multiple fragments while remaining one logical line.

The Page Index maps 64-bit global byte and line ranges to page descriptors. It must be versioned and updated after edits.

### Boundary correctness

Handle UTF-8 sequences split across pages, CRLF split across pages, multi-megabyte lines, syntax tokens spanning pages, edits before later page ranges and snapshots referencing older page-index generations. Decoder/parser overlap is context only; bytes must not be duplicated in the logical document.

## 4. Windowed cache

Cache decoded/indexed working windows, never the authoritative document. Typical resident set: current visible page(s), preceding/following pages for smooth scroll, and pages pinned by selection, composition, parser or save snapshots.

Use bounded LRU/clock-style eviction with pin counts. Dirty edits remain in Piece Tree/Add Store and cannot be lost when a decoded page is evicted. Instrument cache bytes, decoded bytes, page faults, hit ratio, prefetch usefulness, evictions and pinned-page pressure.

## 5. Offset and line mapping

Canonical coordinate is a 64-bit global byte offset. Provide explicit conversion to:
1. UTF-8 code-point boundary / decoded character;
2. UTF-16 offset for Android and LSP;
3. logical line and column;
4. visual row and viewport coordinates.

Line lookup descends by subtree line-break aggregates and scans a bounded chunk/page. Maintain sparse checkpoints in large chunks. CRLF counts as one logical line break even if split across pages. Preserve absence of a final newline.

## 6. Incremental line indexing

For an edit:
1. Identify affected local range plus boundary context.
2. Recompute line-break counts/checkpoints only for affected chunks.
3. Propagate aggregate deltas along the modified tree path.
4. Preserve unaffected subtree summaries.

For extremely long lines, use fragments/checkpoints and incremental layout. Do not allocate one giant per-character line-layout array.

## 7. Snapshots and concurrency

Use immutable roots or copy-on-write nodes. A snapshot records Piece Tree root/version, store references and valid lengths, encoding/BOM/EOL metadata, page-index generation and dirty/version metadata.

Parser, search and save may read a stable snapshot while the UI edits a newer root. Old nodes and Add Store ranges remain alive until all snapshots release them. Every async result carries the source version; stale results are discarded or explicitly rebased.

## 8. Undo/redo

Record inverse logical operations and references to immutable/add-store ranges, not full-document copies. A transaction includes affected range, removed piece references, inserted Add Store range, cursor/selection before/after and document versions.

Group adjacent typing by explicit caret/command/idle boundaries. Do not merge across cursor moves, selection changes, paste, formatter actions or explicit commands. Large replace-all/formatter operations are atomic. Apply a history budget and reclaim unreachable chunks only after history and snapshots release them.

## 9. Search and replace

Traverse a stable snapshot sequentially and carry context across page boundaries. Literal matching carries at least pattern length minus one bytes/characters. Regex must expose a streaming or bounded-window contract; patterns requiring unbounded lookbehind/backtracking need a declared limitation or safe fallback.

Matches store global offsets and document version. Replace-all applies validated edits in reverse offset order or as one transaction so earlier replacements do not shift later targets.

## 10. Syntax and language services

Tree-sitter/TSH consumes snapshots or incremental changed ranges, never a UI-created full-file string. Parse off the main thread, preserve incremental parser state where supported, use global byte ranges, cancel superseded tasks and reject stale results.

A page is not a standalone syntax document. Tokens/comments/strings can span pages; page-local tokenization without cross-page state is incorrect. Bound highlight presentation storage to visible/nearby ranges when possible while retaining structural parse state needed for correct incremental updates.

## 11. Streaming load and save

### Load
1. Open InputStream/SAF descriptor and read bounded chunks.
2. Detect BOM and encoding policy; record line-ending metadata without rewriting bytes.
3. Populate Original Store chunks and Piece Tree leaves incrementally.
4. Build line/page indexes lazily or in cancellable background batches.
5. Render first viewport as soon as enough data is available.

### Save
1. Capture a stable document snapshot.
2. Stream Piece Tree pieces in logical order to a temporary destination.
3. Emit original/add ranges without assembling a full-file buffer.
4. Flush and atomically replace/rename where supported.
5. Update saved-version/dirty state only for the snapshot actually written.
6. If edits occurred during save, the newer version remains dirty.

For SAF providers without atomic replacement, document the weaker guarantee and use provider-appropriate replacement behavior. Handle cancellation, short writes, permission loss and I/O errors without clearing dirty state.

### Lossless requirements

Open-save without text mutation should be byte-identical. Preserve BOM, encoding, CRLF/LF/CR distribution, trailing newline and invalid-byte policy. If an encoding cannot be safely edited, expose an explicit conversion/read-only decision instead of silently normalizing it.

## 12. Memory model

Avoid the common amplification of 100 MiB source bytes into a full UTF-16 copy, a second edit copy and per-character layout/token objects. Keep authoritative content in compact byte stores and materialize bounded windows.

Measure separately: Original Store residency, Add Store, tree nodes, page/line indexes, decoded cache, layout cache, syntax tree/highlight ranges, undo history, pinned snapshots, JNI/native allocations and peak RSS. Memory mapping alone is not a memory strategy.

## 13. Failure modes and safeguards

| Failure | Safeguard |
| --- | --- |
| Piece fragmentation | Coalesce adjacent pieces; snapshot-safe background compaction |
| Long-line memory spike | Fragmented layout and sparse checkpoints |
| Stale page index | Version descriptors; rebuild affected ranges |
| Snapshot leak | Reference-count roots/chunks; expose retention metrics |
| Parser lag | Debounce/cancel; prioritize visible ranges; preserve correctness |
| Cache thrash | Adaptive prefetch based on direction/velocity and memory pressure |
| Save race | Save snapshot version; compare before clearing dirty state |
| Offset truncation | 64-bit internal offsets; validate platform conversions |

## 14. Acceptance fixtures

Use 1 MiB, 8.8 MiB, 32 MiB and 100 MiB fixtures: millions of short lines, one multi-megabyte line, minified JSON, Unicode-heavy source, CRLF, mixed EOL, no final newline, BOM and invalid byte sequences.

Acceptance: first content appears without full decode; edits and navigation work at start/middle/end and across page boundaries; undo/redo restores exact content; search crosses pages; stale parser results cannot overwrite newer versions; unmodified save/reopen is byte-identical; failed/cancelled save never clears dirty state; no OOM/ANR or unbounded memory growth.
