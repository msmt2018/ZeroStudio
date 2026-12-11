# editor-api

Production public contracts for the ZeroStudio editor engine. This module defines stable integration boundaries; it contains no demo/sample APIs and does not depend on editor UI or implementation modules.

## Contract scope

- Editor host/session lifecycle and immutable session snapshots.
- Document identity, revision and global 64-bit byte-offset coordinates.
- Capability discovery for optional editor services.
- Typed operation results and structured API errors.

Implementations are supplied by the editor-core orchestration layer. Public contracts must remain presentation-independent and must not require Compose types.
