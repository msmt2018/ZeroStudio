# Editor Flow Event Protocol

Status: production protocol specification; implementation pending. No tests are introduced in this phase.

## Ownership

| Concern | Authority | Event module responsibility |
|---|---|---|
| Document bytes/tree/pages | Editor Document Engine | Observe committed results; never own or mutate storage |
| DocumentId / ProjectId | Flow Event Contracts | Reuse stable IDs |
| Content version | Editor Document Engine | Bridge to DocumentRevision |
| Delivery order | Core partition | Preserve EventSequence separately |
| Schema compatibility | EventTopic | Keep schemaVersion separate |
| Session view state | EditorSession.stateFlow | Bridge, do not duplicate |
| Persistence | Storage/Repository | Journal SPI; durability only with a real adapter |

A Document is shared content. An EditorInstance is a view bound to that Document. Multiple instances share content revision but own independent cursor, selection, viewport, focus, composition and renderer state.

## Identity and version vocabulary

- DocumentId, ProjectId, EditorInstanceId, OperationId and RequestId reuse Contracts identifiers.
- DocumentRevision is a non-negative, monotonically increasing committed-content revision, mapped losslessly to editor-api DocumentVersion.
- DocumentSequence is the per-document stream ordinal for one stream generation.
- Core EventSequence is the topic/scope partition delivery ordinal.
- schemaVersion describes payload shape.
- JournalCursor describes retained history position.
- StreamGeneration distinguishes a reopened/replaced producer lifetime.

Never use an unqualified Long for two of these domains.

## Coordinate contract

The existing editor API uses canonical UTF-8 byte offsets represented by Long. TextRange is half-open [start,end). UTF-16 line/column is a conversion format, not the canonical edit coordinate. Every event range names the revision against which it is interpreted.

The editor API already defines immutable EditTransaction, sorted non-overlapping edits and reverse application order. Flow Event Editor must map these contracts, not redefine them.

## Committed transaction record

A committed change contains document/project identity, stream generation, before/after revision, document sequence, transaction/operation identity, source editor instance, origin, immutable edit descriptors, post-commit changed ranges and optional bounded payload references.

It is emitted only after the authoritative document owner commits and exposes the resulting state. One transaction advances the document revision once. Undo/redo are new committed transitions and never rewind the revision counter.

No full snapshot, mutable PieceTree/page buffer, Android object, provider or arbitrary callback is carried in ordinary events. Inline replacement text has a strict UTF-8 byte budget; larger content uses immutable leased payload references.

## Consumer consistency

A consumer tracks documentId, streamGeneration, lastAppliedRevision and lastAppliedDocumentSequence.

For each event it validates identity/generation, base revision, sequence continuity and edit descriptors; applies the complete transaction atomically; and advances its cursor only after success. A duplicate is ignored only when its retained receipt matches. Conflicting duplicates, missing sequence or wrong base revision cause an explicit protocol failure and recovery.

## Gap and resynchronization

SYNCHRONIZED -> GAP_DETECTED -> PAUSED -> SNAPSHOT_REQUESTED -> SNAPSHOT_RECEIVED -> SNAPSHOT_VALIDATED -> REBASED -> SYNCHRONIZED. Timeout, stale snapshot, lease failure or unrecoverable journal gap leads to explicit OUT_OF_SYNC.

Resync is correlated, cancellable and bounded. It validates document identity, generation, snapshot revision, byte length and checkpoint cursor. Stale snapshots are closed and rejected. Snapshot leases are closed on all terminal paths unless ownership is explicitly transferred.

## Journal and save

Journal append accepts committed transitions only. It exposes cursor, bounded replay, checkpoint, retention floor and integrity metadata. In-memory Journal is volatile and is not Core SharedFlow replay. Durable delivery requires a real Storage adapter and crash/retention/integrity contract.

Save captures a specific immutable revision. Completion identifies exactly that revision. Saving N while N+1 is edited must leave the document dirty. Dirty is derived from current revision versus last durably saved revision.

## Metadata and event families

Language, syntax mode, read-only, encoding and line-ending metadata have independent configuration revisions unless a conversion rewrites bytes; a byte rewrite is a content transaction.

Families: document lifecycle; content transactions; history; editor instance; cursor/selection/composition; viewport; layout/render; language/lexer/parser/highlight; completion/hover/definition/references/code actions/diagnostics; search/index; formatting; save/external file changes; folding/structure/navigation; collaboration hooks.

This is a domain map, not a requirement to create one class per verb. Create contracts only with a real producer/consumer.
