# Document Recovery

Crash-safe document recovery and unsaved-change restoration.

## Responsibilities

- Persist recovery checkpoints and append-only edit journals for documents with unsaved changes.
- Associate recovery records with stable document identity, base version, resulting version and source metadata.
- Recover the latest valid state after process death or an interrupted editing session.
- Validate journal integrity and truncate or quarantine incomplete/corrupt tails.
- Apply bounded retention, checkpoint compaction and explicit cleanup after a successful save.

## Boundaries

- Recovery is distinct from interactive undo/redo history.
- Store edits and metadata incrementally; never serialize a complete large document into one in-memory buffer.
- Preserve encoding, BOM, line-ending and final-newline metadata.
- Recovery I/O must be asynchronous and cancellable.
- Storage-provider access and document transactions are consumed through stable contracts; dependency edges are added only after API audit.
