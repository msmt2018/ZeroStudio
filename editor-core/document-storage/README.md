# document-storage

Authoritative text storage for editor documents. The module uses the existing `:editor-core:piecetable` implementation directly; it does not introduce a second text buffer.

## Production implementation

`PieceTreeDocumentBuffer` provides:

- Streaming decode through `InputStreamReader` and `PieceTreeTextBufferBuilder` using 64 KiB character chunks.
- Bounded immutable `PieceTreeSnapshot` windows; ordinary reads never call `toString()`.
- Atomic Piece Tree edit batches and slice-backed undo/redo via `applyEditsWithSliceUndo` / `applySliceEdits`.
- Piece Tree regex search with bounded result counts and cancellation callback.
- Piece-by-piece streaming output with optional BOM preservation.
- Storage statistics and threshold-driven compaction, never performed on the input path.
- A per-document read/write lock; edits/compaction are exclusive and snapshots are created under a read lock.

The low-level adapter explicitly uses Piece Tree UTF-16 code-unit offsets. The public Editor API's UTF-8 byte offsets are not cast to Piece Tree offsets; a version-bound coordinate adapter is required at the document-model boundary.

## Large-document invariants

- Piece Tree is the single authoritative mutable text store.
- Undo of large deletions retains Piece Tree slices instead of duplicating deleted text in Strings.
- Streaming save reads immutable snapshots piece-by-piece.
- The full document is never joined into a String for normal editing, viewport reads or save.
- `compactIfNeeded` is an explicit maintenance operation and can require an exclusive write lock.

The underlying Piece Tree implementation and its upstream VS Code MIT provenance remain in `../piecetable`; do not fork or duplicate it.

## Editor API adapters

- `PieceTreeUtf8CoordinateIndex` maps canonical UTF-8 byte offsets to UTF-8/16/32 line coordinates. Sparse checkpoints are version-keyed; snapshots bind the index to the immutable Piece Tree root and remain readable after later edits.
- `PieceTreeDocumentSnapshot` implements the public closeable `DocumentSnapshot` contract with bounded UTF-8 reads and scalar-safe truncation.
- `PieceTreeEditorDocument` is the mutable public `EditorDocument` owner and implements `LargeDocumentAccess`. It validates expected versions and converts transaction byte ranges under the same storage write lock used to commit the Piece Tree edit batch.
- `PieceTreeDocumentHistory` adapts Piece Tree slice undo/redo to public history positions, save points, edit groups and resource budgets. History pruning releases unreachable slice references and preserves the active cursor path.
- `DocumentSaveHandler` persists a stable snapshot. Completion marks the captured history position rather than whichever state happens to be current when asynchronous I/O finishes.
- `PieceTreeDocumentFragmentServer` implements the version-aware LRU fragment cache. Leases pin decoded pages, invalidation detaches stale entries without invalidating existing leases, and prefetch is concurrency-limited.
- `PieceTreeEditorDocument.readWindow()` exposes bounded, contiguous UTF-8 windows; `writeTo()` streams a caller-captured immutable snapshot; storage statistics combine Piece Tree and fragment-cache accounting; explicit compaction and cache-discard operations are available through the large-document contract.

The adapters do not change the Piece Tree's internal UTF-16/Int coordinate model. They enforce the public API's UTF-8/Long coordinate contract at the boundary. The current Piece Tree implementation remains Int-addressed internally; the present 100 MiB target is within that storage address range.
