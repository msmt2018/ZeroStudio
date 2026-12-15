# Editor Flow Event Integration Map

Status: authoritative commit callback and runtime-to-Flow Event adapter implemented; stream-generation registry and snapshot recovery integration pending.

## Dependency direction

flow-event-editor depends on flow-event-core + flow-event-contracts; editor-runtime depends on editor-api + document-engine + flow-event-editor and owns the Android-independent producer bridge.

The Editor module remains Kotlin/JVM and depends on Core + Contracts. Do not depend on Android Library editor-api merely to reuse value classes. Map stable IDs and version/range values at the adapter boundary. Android/Sora integration remains outside the protocol core.

## Existing owners

| Existing source | Responsibility | Integration |
|---|---|---|
| Contracts Identifiers.kt | DocumentId, ProjectId, EditorInstanceId, OperationId, RequestId | Reuse |
| Core Publisher/Subscriber/Envelope/Metadata | typed delivery and provenance | Reuse |
| editor-api EditorTypes.kt | DocumentId/DocumentVersion/UTF-8 byte ranges | Lossless bridge |
| editor-api EditorDocument.kt + CommittedDocumentTransaction.kt | EditTransaction, immutable committed transaction callback, snapshot, save/history | Authoritative producer |
| document-engine PieceTreeEditorDocument.kt | Emits ordered post-commit records; undo/redo use explicit full-replacement records | Implemented; compile verification pending |
| editor-runtime EditorDocumentCommittedTransactionSource.kt | Maps API identities, versions, origins and byte ranges into CommittedTransactionInput; bounded callback channel with explicit overflow | Implemented; compile verification pending |
| editor-runtime EditorDocumentFlowEventBinding.kt | Owns EditorEventAdapter, source teardown, graceful drain and failure reporting | Implemented; compile verification pending |
| editor-runtime/build.gradle.kts | Exposes flow-event-editor integration dependency | Updated; compile verification pending |
| editor-api EditorSession.kt | atomic EditorState StateFlow | Canonical view state |
| editor-runtime EditorDomainEvent/EditorEventHub | coarse DocumentChanged/session facts | Integration point, not duplicate hub |
| flow-event-runtime | Hub/Domain/scope owner | Parent lifecycle |

## Producer integration

The authoritative document engine invokes CommittedDocumentTransactionListener only after commit. PieceTreeEditorDocument preserves base-revision edits and post-commit ranges, and serializes callbacks in commit order outside the mutation lock. The editor-runtime source registers before sampling the initial revision, maps version to DocumentRevision/DocumentSequence, maps origin and correlation IDs, and converts over-budget edits to an explicit full-replacement transition. The callback channel is bounded; overflow closes with a typed failure. StreamGeneration is supplied by the runtime owner and must be advanced on replacement. Journal append and snapshot recovery are still required before this is a complete end-to-end producer.

Editor API listener callbacks execute outside the storage mutation lock and are ordered by the commit queue. The bridge uses bounded admission and explicit overflow failure; it never uses Channel.UNLIMITED or silently drops a committed event. Publication failure does not undo or misreport the committed document edit.

## Consumer integration

- Renderer/layout: revision-tagged invalidation and visible-range state; bounded snapshot reads only.
- Syntax/parser: incremental invalidation and revision-gated output.
- LSP: request/document/version association and stale response rejection.
- Search/index: range invalidation and version-bound indexing.
- Save: exact target snapshot revision.
- Undo/redo: document history owner; resulting commits are new revisions.
- AI/code action/format: expected-revision transaction; conflicts reject or explicitly rebase.
- File watcher/Git: external reconciliation through authoritative transaction.
- Collaboration: actor/remote operation hooks; CRDT/OT remains external.

## Scope and teardown

Document scope is shared across instances. EditorInstance scope owns cursor/selection/viewport/render/query state. Operation scope owns save/format/replace/resync lifecycle. Scope is not an ACL; security is checked at mutation time.

Teardown order: stop instance commands; cancel local collectors; detach instance listeners; when final instance detaches, close Document admission; wait for in-flight publishers/operations; close Journal/payload leases; release Core scope; release storage after snapshot leases close.

## Coarse adapter migration

Existing EditorDomainEvent.DocumentChanged is a post-commit coarse fact, not an incremental protocol. Preserve it for consumers needing only invalidation. Migrate exact-edit consumers to the new stream. If both forms are emitted, share transaction ID/revision and define deduplication. Remove the coarse form only after a complete consumer audit. Never create a second global bus or second editor hub.


## Producer bridge implementation status — 2026-12-15

The current PR branch now contains the following production path:

`EditTransaction → PieceTreeEditorDocument commit → CommittedDocumentTransaction → EditorDocumentCommittedTransactionSource → EditorEventAdapter → DocumentChangeDispatcher`

The source registers its callback before sampling the initial revision. Events that race with initial-cursor sampling are buffered and filtered if already represented by that cursor. Sequence is derived from the committed document version because the authoritative owner increments the version exactly once for every committed edit/history operation. A producer lifetime receives its StreamGeneration from the external runtime owner.

Oversized edits, excessive descriptor counts and undo/redo are emitted as explicit full-replacement records, not truncated inline deltas. The receiving stream must resolve these through the versioned DocumentSnapshotProvider/resync path. That recovery connection, generation registry, journal/payload retention and consumer wiring remain open. No test source was added.


## Generation ownership

`editor-runtime/DocumentStreamGenerationAllocator` allocates globally monotonic producer generations without a per-document counter map. A replacement caller passes the active stream generation to `next(previous)`; the result is strictly newer. The allocator default is process-local. If a durable Journal survives process restart, the runtime must restore the allocator high-water mark from persisted generation metadata before opening a replacement stream.


Full-replacement transitions are not ordinary empty edits. `DocumentChangeProcessor` now detects them before calling the projection applier, records the minimum required revision/sequence and pauses the consumer with `PROJECTION_REQUIRES_SNAPSHOT`. A version-matched snapshot and cursor rebase are mandatory before resuming.
