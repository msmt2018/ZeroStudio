# Editor Android Integration Source Map and Status

Date: 2026-12-15
Branch: `feat/flow-event-editor-production`
Status: production integration sources committed; exact-head compile verification pending.
Test-source planning and implementation: **deferred by the Editor production-source gate**.

## Purpose and ownership boundaries

This map covers Android-side adapters that connect the Kotlin/JVM Editor event protocol to Android lifecycle and callback surfaces. It does not declare the underlying editor-api, Sora, DocumentProvider, FileWatcher, or EditorSession implementation complete.

- `:flow-event:flow-event-editor` remains the protocol/domain layer and accepts only authoritative post-commit `CommittedTransactionInput` records.
- `:flow-event:flow-event-android` is the Android lifecycle/callback integration layer.
- Existing Sora `ContentListener` callbacks (`beforeReplace`, `afterInsert`, `afterDelete`) are mutation notifications, not the authoritative transaction boundary: they do not carry the event protocol's transaction ID, before/after DocumentRevision, DocumentSequence, StreamGeneration, or operation correlation. Do not feed them directly into the committed transaction adapter.
- The editor-api owner must construct a complete immutable commit record after the atomic document transaction succeeds. Sora callback observations may inform that owner but cannot independently allocate authoritative revision/sequence identity.
- Existing EditorSession remains authoritative for cursor/selection/viewport state; this integration layer only lifecycle-gates the read-only projection.
- Core EventBus/Runtime ownership and per-document stream registry remain as specified in their owning modules; no second global event bus or parallel document state store is introduced.

## Source map

| Source | Responsibility | Status |
|---|---|---|
| `flow-event/flow-event-android/build.gradle.kts` | Public dependency on Editor protocol module, exposing types used by the adapter API | UPDATED_UNVERIFIED |
| `flow-event/flow-event-android/src/main/kotlin/com/zerostudio/idea/flow/event/android/editor/CommittedTransactionCallbackSource.kt` | Convert authoritative post-commit callback records into bounded cold Flow; overflow closes explicitly, not silent drop | IMPLEMENTED_UNVERIFIED |
| `flow-event/flow-event-android/src/main/kotlin/com/zerostudio/idea/flow/event/android/lifecycle/LifecycleCommittedTransactionAdapter.kt` | Lifecycle active-interval owner for EditorEventAdapter and fresh TransactionBatcher; stop cancels collection and triggers bounded final flush | IMPLEMENTED_UNVERIFIED |
| `flow-event/flow-event-android/src/main/kotlin/com/zerostudio/idea/flow/event/android/lifecycle/LifecycleEditorSessionProjection.kt` | Lifecycle-gate read-only EditorSession StateFlow projection; teardown collector handle per active interval | IMPLEMENTED_UNVERIFIED |
| `flow-event/flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/api/EditorEventAdapter.kt` | Consume immutable committed transaction Flow and dispatch bounded contiguous batches | EXISTING_UNVERIFIED |
| `flow-event/flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/projection/EditorSessionStateProjection.kt` | Publish view state projections without owning parallel state | EXISTING_UNVERIFIED |

## Lifecycle and failure semantics

1. Callback registration returns an exception-safe, exactly-once unregister handle via `ListenerRegistration`.
2. Callback Flow capacity is finite. If callback delivery cannot enter the buffer, the Flow terminates with explicit overflow failure; the committed transaction is not silently discarded.
3. The EditorEventAdapter is single-start. Each Lifecycle STARTED interval creates a new adapter/batcher; no reuse after cancellation.
4. Lifecycle stop cancels active callback collection. The EditorEventAdapter attempts a bounded non-cancellable tail flush; downstream result must be observed and storage/stream failure handled by the owner.
5. The lifecycle gate does not imply replay of ephemeral events emitted while inactive. For committed document changes, the authoritative stream cursor and snapshot/journal recovery mechanism remains responsible for catch-up.
6. StateFlow projections re-attach per active interval and observe latest state; they are not an event-history transport.
7. No raw text, query strings, or mutable Sora Content objects are stored in event callback adapters.

## Remaining production responsibilities

- Concrete EditorSession/editor-api implementation that creates authoritative transaction records after atomic commit.
- Sora transaction callback integration at the editor-api transaction boundary; ContentListener-only implementation is insufficient for identity/revision guarantees.
- Runtime-owned Document and EditorInstance scope provisioning/retirement integration with real session lifecycle.
- FileProvider/FileWatcher producers and atomic external-file reconciliation wiring.
- Durable Journal backend and storage/payload retention implementation.
- Renderer visible-range consumer and parser/LSP request cancellation integration.
- Exact-head compilation and performance evidence.

These responsibilities are not marked completed merely because the protocol contracts exist. No Editor test source or test-plan artifact is included in this increment.



## Runtime lifecycle owner — 2026-12-15 (PR #644)

The `:editor-core:editor-runtime` integration layer now includes:
- `EditorDocumentJournalFactory`
- `EditorDocumentStreamRuntimeConfig`
- `EditorDocumentStreamSession`
- `EditorDocumentStreamRuntime`

These classes own document producer generations and lifecycle. They do not add Android UI dependencies to `:flow-event:flow-event-editor` and do not create a second document/session state owner. Exact-head compilation and lifecycle acceptance remain pending. No Editor test sources were added.


## Android adapter compile-error remediation — 2026-12-16 (PR #644)

Production corrections applied to two existing Kotlin sources:
- `CommittedTransactionCallbackSource.kt` now uses the actual module API `callbackFlowFromListener`, with a finite default capacity sourced from `EventDeliveryOptions.DEFAULT_BUFFER_CAPACITY` (64), rather than referencing the nonexistent `CallbackFlowAdapter` class. Listener registration remains owned by the callbackFlow await-close path, and the callback adapter explicitly terminates on overflow.
- `LifecycleCommittedTransactionAdapter.kt` now passes `dispatcher.documentId` into `EditorEventAdapter`, binding the lifecycle-managed collector to the same document identity owned by its dispatcher. This fixes the reported missing constructor argument without adding an independently configured document ID.

These are source fixes for compiler diagnostics observed at head `f85f41f...`; the resulting newer head still requires exact-head Gradle/Actions verification. No test source changed.
