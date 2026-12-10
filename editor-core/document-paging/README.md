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
