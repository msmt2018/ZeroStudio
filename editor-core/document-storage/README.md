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
