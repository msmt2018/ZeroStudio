# Editor Flow Event Integration Map

Status: producer stream lifecycle and generic consumer replay/snapshot recovery orchestration have production sources; concrete projection adapters and durable storage remain pending.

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



## Runtime producer owner — 2026-12-15 (PR #644)

`EditorDocumentStreamRuntime` is the sole owner for producer lifetime operations. Callers provide the authoritative `EditorDocument`, optional `ProjectId`, owner `CoroutineScope`, and optional `EditorDocumentJournalFactory`. The Runtime allocates `StreamGeneration`, constructs `EditorDocumentCommittedTransactionSource`, seeds `DocumentChangeStream` from the source initial revision/sequence, creates `DocumentChangeDispatcher`, registers/replaces through `DocumentStreamRegistry`, and starts one `EditorDocumentFlowEventBinding`.

Replacement always creates a new generation. Consumers must acquire a fresh snapshot before registering on the replacement stream. Closing stops and joins the producer before stream and Journal teardown. A DRAIN timeout is returned as false and followed by explicit IMMEDIATE closure so a stopped producer is not retained as an open registry entry.

The Journal factory is dependency injection only. Returning null selects no Journal; `InMemoryDocumentChangeJournal` remains VOLATILE. Durable Journal storage, payload retention, consumer resync binding and concrete consumers remain incomplete. The four Runtime owner files are outside the 128-file Editor protocol module inventory.


## Snapshot recovery provider — 2026-12-15

`EditorDocumentStreamSession.snapshotProvider` now exposes the concrete Runtime provider for the active producer generation. The provider acquires an immutable `EditorDocument.snapshot()`, maps `DocumentVersion(V)` to `DocumentRevision(V)` and `DocumentSequence(V)` exactly as the producer bridge does, and validates the request's document ID, stream generation and minimum recovery cursor. Its lease converts bounded UTF-8 byte-range reads to `SnapshotChunk`; it never reads the mutable document after acquisition or joins the full document. Stopping/replacing a session retires the provider so stale session references cannot start new snapshot acquisitions. Consumers still supply their own atomic projection installer and cursor rebaser; the generic runtime cannot safely invent renderer/parser/search projection semantics.


## Consumer runtime integration — 2026-12-15 (PR #644)

The producer Runtime session is now consumable through `EditorDocumentConsumerRuntime` in the same `:editor-core:editor-runtime` owner module:

- Attach requires the supplied `ConsumerRevisionState` to match the exact document ID, stream generation, revision and sequence at the live stream head. A stale initial projection is rejected.
- One `DocumentConsumerId` and `DocumentConsumerRegistration` are created per attached projection. The Runtime owns the `EditorStreamHandle` Job and deterministic detach/close.
- Recovery attempts bounded Journal replay before requesting a version-bound snapshot. Journal page size, bytes, rounds, snapshot attempts and timeout are configured explicitly.
- Snapshot installation waits for the stream to reach the acquired snapshot cursor and rejects an acquisition that is already behind the stream head. The snapshot is reacquired within the configured retry budget.
- The stream registration is rebased to the exact installed/replayed cursor before the consumer resumes.
- Journal durability is exposed as VOLATILE/DURABLE metadata; this integration does not upgrade an in-memory journal to durable.

The Runtime does not implement projection semantics. Each renderer/parser/search consumer must provide an atomic `DocumentChangeApplier` and `DocumentSnapshotInstaller`. These concrete adapters, durable Journal/payload retention, FileProvider/FileWatcher producers and legacy EventBus migration remain open. No Editor test source or test plan was added; exact-head compilation remains unverified.


## Registration-to-collector handoff — 2026-12-15

The consumer runtime now reserves a registration before launching its collector. The stream tracks pending reservations separately from attached collectors. If a document commit lands in this handoff window, the stream records the new committed head and marks all consumers snapshot-required rather than publishing into a SharedFlow with no subscriber and silently losing the delta. The collector can attach with its stale reserved cursor only while that explicit gap flag is set; the recovery coordinator must replay or install a snapshot and rebase the registration before normal collection resumes.

The consumer session unregisters a reservation if its collector is cancelled before attachment. Stream DRAIN waits for both pending and attached registrations. This is production source integration, not test evidence.


## Audit delta (2026-12-15)

Journal/payload contract review confirmed that the current SPI does not constitute a durable backend. InMemoryDocumentChangeJournal is VOLATILE and does not pin external ChangePayloadReference resources. The payload store contract calls for bounded range reads and complete SHA-256 verification; concrete lifecycle retention remains unimplemented. Integration map completion must require actual Storage-owner atomicity, payload retention through Journal eviction/checkpoint, and concrete consumer/producer adapters. This is not a completion claim.


## Durable Journal ownership and integration — planned tranche D-Journal (2026-12-15)

The current `EditorDocumentJournalFactory` is a producer-lifetime seam; it does not itself provide persistence. The existing `DocumentChangeJournal` SPI and `InMemoryDocumentChangeJournal` remain the contract and volatile implementation respectively.

The durable adapter must be owned by editor-runtime, while storage mechanics are isolated behind internal storage interfaces. Runtime owns the journal lifetime; journal owns committed serialized records and payload retention handles. The authoritative EditorDocument remains the source of truth for current text and snapshot acquisition.

Required integration ordering:
1. Allocate a never-reused StreamGeneration using persisted high-water metadata.
2. Open/recover journal and validate document/generation identity.
3. Seed producer cursor from authoritative document snapshot/version.
4. Append validated committed batches before advertising replay availability.
5. On close/replace, stop admission and drain producer/consumer work, close journal, release retained payload leases, then retire snapshot provider.

Replay must return an explicit expired/unavailable result rather than pretending continuity. Full-replacement markers and consumer overflow continue to require a version-bound snapshot installer; journal durability does not substitute for projection installation.

Concrete projection adapters (renderer/layout, syntax/parser/LSP, search/index, save/history and file-provider) and legacy EventBus call-site migration remain unimplemented and are separate production map entries. No Editor test source or test plan is authorized by this tranche.
