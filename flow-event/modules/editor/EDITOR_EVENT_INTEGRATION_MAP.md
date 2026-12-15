# Editor Flow Event Integration Map

Status: ownership and integration design; implementation pending.

## Dependency direction

flow-event-core -> flow-event-contracts -> flow-event-editor -> editor-runtime integration adapter.

The Editor module remains Kotlin/JVM and depends on Core + Contracts. Do not depend on Android Library editor-api merely to reuse value classes. Map stable IDs and version/range values at the adapter boundary. Android/Sora integration remains outside the protocol core.

## Existing owners

| Existing source | Responsibility | Integration |
|---|---|---|
| Contracts Identifiers.kt | DocumentId, ProjectId, EditorInstanceId, OperationId, RequestId | Reuse |
| Core Publisher/Subscriber/Envelope/Metadata | typed delivery and provenance | Reuse |
| editor-api EditorTypes.kt | DocumentId/DocumentVersion/UTF-8 byte ranges | Lossless bridge |
| editor-api EditorDocument.kt | EditTransaction, EditResult, snapshot, save/history | Authoritative producer |
| editor-api EditorSession.kt | atomic EditorState StateFlow | Canonical view state |
| editor-runtime EditorDomainEvent/EditorEventHub | coarse DocumentChanged/session facts | Integration point, not duplicate hub |
| flow-event-runtime | Hub/Domain/scope owner | Parent lifecycle |

## Producer integration

The authoritative document engine invokes its change listener only after commit. The adapter validates identity and monotonic version transition, maps to DocumentRevision, creates one immutable transaction record, sequences it per document generation, and appends to the configured Journal SPI. It publishes no pre-commit event.

Editor API listener callbacks execute outside the storage mutation lock. If callback delivery cannot suspend, use bounded admission and explicit REJECT/gap recovery; never Channel.UNLIMITED. Publication failure does not undo or misreport the committed document edit.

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
