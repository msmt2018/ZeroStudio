# editor-event (component of editor-runtime)

Editor-domain event payloads and scope conventions implemented inside `:editor-core:editor-runtime`, built on the shared `:flow-event:flow-event-core` runtime. There is no standalone `:editor-core:editor-event` Gradle project.

## Ownership

- `flow-event-core` owns typed topics, envelopes, event identity/sequence, scope-partitioned delivery, bounded backpressure, dispatch policy, subscriber failure handling, managed subscription handles and registry lifecycle.
- `editor-event` owns editor-domain payloads, the stable editor topic, document-to-scope mapping and an editor-session-scoped facade.
- `EditorSession.stateFlow` remains the canonical conflated editor state stream. Discrete facts such as committed document changes remain domain events.
- The editor facade closes only subscriptions registered through `subscribe()`. Direct collectors of `events(scopeId)` remain caller-owned and must be cancelled by their collecting Job. It never closes the shared application event bus or caller-owned coroutine scope.
- Use the returned `SubscriptionHandle.cancelAndJoin()` when teardown must wait for one managed collector to finish before releasing dependent resources.

## Delivery rules

- Publish document mutations only after the authoritative document transaction commits.
- Keep `DocumentVersion` in the event payload; Flow Event's schema version describes the event contract, not the document revision.
- Use one stable `ScopeId` per logical document when events should be shared by multiple editor instances for that document.
- Use explicit workspace/project/session scopes for events that are not document-owned. Do not send all document events through one global partition.
- Events carry identifiers, versions and bounded ranges, never whole snapshots, text buffers, Android views, activities or contexts.
- SharedFlow delivery is process-local and ephemeral. `Accepted` is admission, not consumer acknowledgement; it does not provide persistence, replay or retry.
- High-frequency cursor/viewport updates should use state/conflation semantics where appropriate. Ordered content changes must not be silently dropped; choose a delivery policy consistent with the Flow Event core contract.

## Verification

Run the repository-configured tasks:

```shell
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
./gradlew :editor-core:editor-runtime:compileDebugKotlin :editor-core:editor-runtime:testDebugUnitTest
```

These commands are verification instructions, not evidence that they have run.


Current source location: `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/`. Source presence is verified; producer wiring and exact-head build/test remain unverified.
