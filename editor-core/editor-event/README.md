# Editor Event Runtime

`:editor-core:editor-event` provides the production, process-local Kotlin Flow event bus for editor-domain facts. It is intentionally separate from `EditorSession.stateFlow`: state streams conflate to the latest coherent snapshot, while domain events represent discrete committed facts.

## Runtime components

- `EditorDomainEvent.kt`: immutable event payloads for committed document changes, selection and viewport transitions, session lifecycle and indexing progress. Payloads carry document identity and revision when applicable and do not retain text snapshots or UI/provider objects.
- `EditorEventBus.kt`: public publication/subscription boundary, including document-scoped cold streams.
- `EditorEventHub.kt`: bounded `SharedFlow` broadcast implementation with sequence envelopes, configurable buffer overflow behavior, cancellation propagation and explicit close admission.

## Delivery and ownership

- The bus is in-process and non-durable; replay is zero. Events published without subscribers are not retained.
- The default extra buffer capacity is 64 and overflow defaults to `SUSPEND`. Hosts may select `DROP_OLDEST` or `DROP_LATEST` only when lossy delivery is acceptable.
- Collectors and collection jobs are owned by subscribers. The bus does not create a coroutine scope or cancel collector jobs when closed.
- Sequence numbers are unique and increasing in envelope allocation order. Concurrent producer completion order is not guaranteed to match sequence allocation order.
- Closing rejects calls that begin after closure. A publication admitted before a close race may finish.
- A document event is published only after the document/session owner commits its transition. This module does not mutate document, cursor, viewport or indexing state.

## Validation

`EditorEventHubTest` exercises event envelope metadata and sequence progression, document-scoped filtering, closed-hub admission and event payload invariants. Test execution and Gradle build status must be established by CI; the presence of test source is not a pass claim.
