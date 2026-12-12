# editor-event P1 implementation status

> Branch: `feat/editor-event-p1-typed-flow-runtime`
> Flow Event dependency: `:flow-event:flow-event-core`
> State: SOURCE / TEST SOURCE. BUILD and UNIT_TEST are not yet verified.

## Production implementation

- `EditorDomainEvent.kt`: validated committed-document and session-lifecycle payloads implementing the shared Flow Event `Event` marker. Event identity, sequence and envelope metadata are not duplicated here.
- `EditorEventBus.kt`: editor-facing API for publishing, scoped Flow collection and managed subscription handles. Its public delivery types come from flow-event-core.
- `EditorEventHub.kt`: adapter over `EventPublisher` and `EventSubscriber`; it delegates to the shared typed topic and uses a private `SubscriptionRegistry` for this facade's collectors. Closing the facade does not close the application-scoped core bus or caller-owned CoroutineScope.
- `EditorEventScopes`: stable application/document scope IDs. The document scope is derived from `DocumentId` and shared across editor instances for the same logical document.
- `EditorEventMetadata`: default provenance factory. Document revision remains in the domain payload; Flow Event schema version remains a separate contract version.

## State/event boundary

- Cursor, selection and viewport are not duplicated as discrete event payloads. `EditorSession.stateFlow` is their canonical, version-consistent current-state stream.
- High-rate progress/state publications must use `StateEventStream` or another explicitly conflated contract rather than the generic ordered event topic.
- `DocumentChanged` is emitted only after the authoritative transaction commits; its `DocumentVersion` identifies that committed revision.

## Test source

- `EditorEventHubTest.kt`: verifies core envelope/sequence use, document-scope isolation, adapter close ownership, managed subscription handle/registry behavior, scope metadata validation and payload invariants.

## Integration gap

This increment is a production adapter and event contract, not end-to-end session wiring. `EditorDocument`/`EditorSession` owners must publish only after successful commits and must not publish stale document versions as current. Workspace/project/session scopes and high-frequency state stream owners still need explicit integration. No durable delivery, replay or acknowledgement is claimed.

## Validation

No Gradle build or unit test execution has been completed on this exact branch head. Required CI tasks:

- `:flow-event:flow-event-core:test`
- `:flow-event:flow-event-core:check`
- `:editor-core:editor-event:compileDebugKotlin`
- `:editor-core:editor-event:testDebugUnitTest`

Do not label BUILD or UNIT_TEST passed until exact-head workflow evidence exists.
