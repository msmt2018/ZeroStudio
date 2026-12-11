# editor-api

Production public contracts for the ZeroStudio editor engine. This module defines stable integration boundaries; it contains no demo/sample APIs and does not depend on editor UI or implementation modules.

## Contract scope

- Editor host/session lifecycle and immutable session snapshots.
- Document identity, revision and global 64-bit byte-offset coordinates.
- Capability discovery for optional editor services.
- Typed operation results and structured API errors.
- Optimistic-concurrency single-edit requests and atomic multi-edit transaction contracts.
- Revision-captured save requests, structured save outcomes and persistence extension capability.
- Explicit transaction rejection outcomes; implementations must not partially apply a rejected transaction.
- Engine resource budgets, per-session policy and validated lifecycle transition semantics.

## Transaction contract

`EditorEditTransaction` contains a non-empty, ordered list of non-overlapping replacements against one document revision. Implementations supporting multi-edit atomicity expose `TransactionalEditorDocument`; implementations without that capability remain compatible with the base `EditorDocumentModel` interface.

A committed transaction reports one resulting revision and its aggregate affected range. A rejected transaction reports the current revision and leaves the document unchanged. Transaction limits and storage-specific validation remain implementation responsibilities.

## Save contract

`SaveableEditorSession` exposes suspendable save operation using a captured expected revision, optional destination URI and explicit byte-metadata/atomic-replacement options. Results distinguish successful persistence (including persisted revision, bytes written and whether concurrent edits leave the document dirty), policy rejection, and classified persistence failure.

The contract requires large-file implementations to use streaming writes and forbids materializing the complete logical document to fulfill a save. Actual provider, encoding, byte-preservation and persistence implementation belongs in the IO/orchestration modules.

`EditorEngineConfiguration` defines bounded page residency, read-window, transaction, undo-history and concurrent-I/O budgets. `EditorSessionOptions` may tighten (never widen) engine limits. `EditorSessionLifecycle.canTransitionTo` defines the legal lifecycle graph; `EditorSessionFailure` carries revision-tagged failure state without exposing implementation internals.

Implementations are supplied by the editor-core orchestration layer. Public contracts must remain presentation-independent and must not require Compose types.
