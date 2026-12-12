# document-paging

Bounded, version-aware page cache over the authoritative Piece Tree document storage.

## Production implementation

`PieceTreePageCache`:

- Reads fixed-size UTF-16 windows from immutable Piece Tree snapshots.
- Uses document version + page index as the cache identity.
- Invalidates cached pages when a new document version is observed.
- Enforces a byte budget with least-recently-used eviction.
- Returns immutable page strings; it never mutates or becomes the source of truth for document text.

Pages are viewport/cache windows, not separate documents. Global document identity and edits remain in Piece Tree storage.

## Limits

Piece Tree's current core coordinate storage uses Int UTF-16 offsets. The 100 MiB product target fits this representation, but the public document API remains 64-bit and must use an explicit byte-offset/UTF-16 mapping layer. The page cache does not claim support for offsets beyond the underlying Piece Tree's Int limit.


## Relationship to Paged Document Engine

`:document-paging` owns the single page index/cache/fragment lease implementation. `:paged-document-engine` is a separate orchestration layer above it: session lifecycle, generation fencing, page demand and consumer coordination. It must not add another LRU or duplicate fragment payload store.

The current `PieceTreePageCache` is UTF-16 Int-offset based and remains a legacy implementation pending consolidation. The target page contract uses global UTF-8 byte offsets (`Long`) and immutable `DocumentSnapshot` versions. The existing `PieceTreeDocumentFragmentServer` is currently located in `document-storage`; its migration to this module is blocked until `PieceTreeEditorDocument` is moved to `document-model` and the dependency direction is corrected.
