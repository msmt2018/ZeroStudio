# Actions Core

The :core:actions:core module is the framework-independent Kotlin/JVM domain and registry layer for ZeroStudio Actions.

## Dependency contract

- Kotlin/JVM and kotlinx-coroutines-core only.
- No Android SDK, AndroidX UI, Compose, Material 3, Fragment, View, Drawable or Android Menu types.
- Android and Compose integrations belong in adapter modules and consume the contracts exported here.

## Implemented contracts

- Stable typed IDs for actions, providers, groups, contexts, revisions and task identities.
- Immutable action metadata, context snapshots, state values and typed execution arguments.
- Explicit execution outcomes, navigation requests and host-interaction requests.
- Stateless handler contract separating context evaluation from execution.
- Thread-safe copy-on-write registry with immutable versioned snapshots, explicit duplicate policy, provider-scoped removal and generation-safe registration handles.

## Runtime guarantees

- Registry mutation is serialized; readers only access immutable snapshots.
- Duplicate ActionIds are rejected unless replacement is explicitly requested.
- A registration handle can only remove the exact generation it created.
- Provider removal is scoped to the provider identity captured at registration.
- Closing the registry is idempotent, clears the published snapshot and rejects later mutations.
- Context, query, definition and result collection inputs are defensively copied at the boundary.

## Verification

The module owns JVM unit tests for duplicate handling, replacement, stale registration handles, provider removal, deterministic query ordering, concurrent registration and close semantics. A module is not considered validated until its Gradle test task and dependent Android compilation have completed successfully.
