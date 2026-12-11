# editor-api

Production public contracts for the ZeroStudio editor engine. This module defines stable integration boundaries; it contains no demo/sample APIs and does not depend on editor UI or implementation modules.

## Contract scope

- Editor host/session lifecycle and immutable session snapshots.
- Document identity, revision and global 64-bit byte-offset coordinates.
- Capability discovery for optional editor services.
- Typed operation results and structured API errors.
- Optimistic-concurrency single-edit requests and atomic multi-edit transaction contracts.
- Explicit transaction rejection outcomes; implementations must not partially mutate a document when a transaction is rejected.

## Transaction contract

`EditorEditTransaction` contains a non-empty, ordered list of non-overlapping replacements against one document revision. Implementations supporting multi-edit atomicity expose `TransactionalEditorDocument`; implementations without that capability remain compatible with the base `EditorDocumentModel` interface.

A committed transaction reports one resulting revision and its aggregate affected range. A rejected transaction reports the current revision and leaves the document unchanged. Transaction limits and storage-specific validation remain implementation responsibilities.

Implementations are supplied by the editor-core orchestration layer. Public contracts must remain presentation-independent and must not require Compose types.
