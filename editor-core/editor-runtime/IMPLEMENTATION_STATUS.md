# Editor-domain Flow Event adapter — implementation status

> Audited main HEAD: `51eea4b8493dee89ed6df91552e8235c93099ec4` (2026-12-12)
> Gradle owner: `:editor-core:editor-runtime`
> Shared delivery dependency: `:flow-event:flow-event-core`
> Status: SOURCE + TEST SOURCE. Producer wiring, BUILD and UNIT_TEST are not yet verified.

## Mainline location

The editor-event capability is a logical component inside the consolidated `:editor-core:editor-runtime` project. It is **not** a standalone `:editor-core:editor-event` Gradle module. The source tree contains three production Kotlin files and one test Kotlin file.

## Production implementation

- `src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt`: immutable committed-document and session-lifecycle payloads implementing the shared Flow Event `Event` marker.
- `EditorEventBus.kt`: editor-facing API for publishing, scoped Flow collection and managed subscription handles. Public delivery/envelope/scope types come from flow-event-core.
- `EditorEventHub.kt`: adapter over `EventPublisher` and `EventSubscriber`; it delegates to one typed topic and owns a facade-local `SubscriptionRegistry`. Closing the facade does not close the application-scoped Core bus or caller-owned `CoroutineScope`.
- `EditorEventScopes`: stable application/document scope IDs. The document scope derives from `DocumentId` and is shared across editor instances for the same logical document.
- `EditorEventMetadata`: default provenance factory. Document revision remains in the domain payload; Flow Event schema version remains a separate contract version.

## State/event boundary

- Cursor, selection and viewport are not duplicated as discrete event payloads. `EditorSession.stateFlow` is their canonical version-consistent current-state stream.
- High-rate progress/state publications must use `StateEventStream` or another explicitly conflated contract, not the generic ordered domain topic.
- `DocumentChanged` is emitted only after the authoritative transaction commits; `DocumentVersion` identifies that committed revision.
- The payload contains document identity/version and changed ranges; it does not retain snapshots, text buffers, Android UI objects or provider implementations.

## Test source

`src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` covers:
- Core envelope and sequence use.
- Document-scope isolation.
- Adapter close ownership and shared-bus survival.
- Managed subscription handle/registry behavior.
- Scope metadata validation and payload invariants.

## Integration gap

This is a production adapter and event contract, not end-to-end session wiring. The current source tree does not show document-model/editor-model runtime producers publishing through the adapter. The authoritative transaction owner must publish only after successful commit and must not publish stale document versions. Workspace/project/session scope factories and high-frequency state stream owners still need explicit integration.

No durable delivery, replay or acknowledgement is claimed.

## Verification

The current mainline Core workflow is blocked before tests by:
- unresolved `onAwait` in `InMemoryEventBus.kt`;
- duplicate `EventId` declarations in `EventId.kt` and `EventIdentity.kt`;
- duplicate `EventSequence` declarations in `EventSequence.kt` and `EventIdentity.kt`.

Latest main Build Android APK #3340 and Actions Core Validation #396 were cancelled. No exact-head build or unit-test success is recorded for this adapter.

Required tasks after Core compile blockers are fixed:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
./gradlew :editor-core:editor-runtime:compileDebugKotlin :editor-core:editor-runtime:testDebugUnitTest
```
