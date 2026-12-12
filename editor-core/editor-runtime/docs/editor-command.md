# Editor Command

Editor command definitions, registration and execution orchestration.

## Responsibilities

- Define typed command identifiers, descriptors, arguments and execution results.
- Register built-in and extension-provided commands.
- Execute commands against an explicit editor/document context.
- Coordinate command transactions, selection/caret updates and cancellation.
- Support command enablement and capability checks without coupling commands to a specific UI toolkit.

## Boundaries

- Commands must use document transaction APIs rather than mutating storage directly.
- Undo/redo history remains owned by the document transaction/history layer.
- Key-event and IME interpretation belongs to editor input; command dispatch is the execution boundary.
- Do not depend on Activity, Fragment, View or Compose types in command contracts.
