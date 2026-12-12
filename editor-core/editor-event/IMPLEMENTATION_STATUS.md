# editor-event P1 implementation status

> Branch: `feat/editor-event-p1-typed-flow-runtime`
> Current source head at status creation: `f16dab4eb0811a5e8aa6026c9c3a07172bf981ca`
> State: SOURCE / TEST SOURCE. BUILD and UNIT_TEST are not yet verified.

## Production implementation

- `EditorDomainEvent.kt`: validated immutable event types and sequence/timestamp envelope.
- `EditorEventBus.kt`: public API for event publication and subscription via Kotlin Flow.
- `EditorEventHub.kt`: bounded in-process SharedFlow implementation, configurable overflow, atomic sequence IDs, document scoped stream and explicit close admission behavior.

## Test source

- `EditorEventHubTest.kt`: envelope metadata/sequence, scoped filtering, close rejection and event payload invariant checks.

## Integration gap

This increment is a production event runtime primitive, not end-to-end session wiring. `EditorDocument`/`EditorSession` owners must emit only after successful commit, and stale document versions must not be published as current. Subscriber-owned collection jobs are not closed by the hub. Event delivery is non-durable, replay-free, and overflow policy must be selected consciously.

## Validation

No Gradle execution is available through the current GitHub connector operation. Required CI tasks:

- `:editor-core:editor-event:compileDebugKotlin`
- `:editor-core:editor-event:testDebugUnitTest`

Do not label BUILD or UNIT_TEST passed until exact-head workflow evidence exists.
