# Editor Core Source Map Delta — editor-event P1

> Date: 2026-12-12. This addendum is authoritative for the `editor-event` increment on branch `feat/editor-event-p1-typed-flow-runtime`. It extends, but does not rewrite, the comprehensive source map.

## Architecture reconciliation

The editor event module must not implement a second SharedFlow bus. The shared `:flow-event:flow-event-core` module owns generic delivery mechanics; `:editor-core:editor-event` owns editor-domain semantics and a thin adapter.

| Concern | Owner | Editor integration |
|---|---|---|
| Event marker, typed topic/schema identity | `flow-event-core` | `EditorDomainEvent : Event`; one stable editor topic |
| Envelope, event ID, sequence and metadata | `flow-event-core` | Document revision remains in `EditorDomainEvent` payload |
| Scope-partitioned Flow broadcast and bounded backpressure | `flow-event-core` | Stable `ScopeId` derived from logical `DocumentId` |
| Subscriber dispatch, failure isolation and managed handles | `flow-event-core` | `EditorEventHub` delegates to `EventSubscriber.subscribe` |
| Facade-local subscription ownership | `editor-event` | `EditorEventHub` owns a `SubscriptionRegistry`, not the shared bus |
| Editor event payloads and document scope convention | `editor-event` | Committed document changes and session lifecycle facts |
| Current editor state | `editor-api` / `EditorSession` | Cursor, selection and viewport remain in existing `EditorSession.stateFlow`; no duplicate `EditorStateStream` |
| High-rate progress/state | Owning feature / `flow-event-core` | Use `StateEventStream` or a dedicated conflated stream, not the ordered domain-event topic |

## Source status on this branch

| Source path | Status | Responsibility |
|---|---|---|
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt` | SOURCE | Immutable typed editor-domain payloads implementing Flow Event's `Event` marker. |
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventBus.kt` | SOURCE | Editor-facing publish/collect/subscribe contract using Flow Event delivery and envelope types. |
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHub.kt` | SOURCE | Adapter over core publisher/subscriber; facade-local managed subscription registry and document scope helpers. |
| `editor-core/editor-event/src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` | TEST SOURCE | Core envelope integration, scope isolation, facade close ownership, managed subscription and payload validation. |

## Dependency and integration rules

- `editor-event` exports `:flow-event:flow-event-core` because its public API exposes core delivery, envelope, scope and subscription types.
- The facade must not instantiate or close an application-level bus implicitly. The host injects the shared `EventPublisher`/`EventSubscriber` implementation.
- `EditorEventHub.close()` cancels only subscriptions registered by that facade. The owner of a Flow Event scope releases its sequence metadata only after all publishers and subscriptions for that scope have stopped.
- Document changes publish only after the authoritative document transaction commits. The event's `DocumentVersion` must identify that committed version.
- `EditorSession.stateFlow` remains the canonical conflated state stream; no duplicate `EditorStateStream` is introduced.

## Acceptance and remaining work

- Source and test source are present on this branch; BUILD and UNIT_TEST remain unverified.
- Runtime producers in `document-model` and `editor-model` are not wired yet.
- Add workspace/project/session scope factories only when their owning model contracts are implemented.
- Do not use the generic broadcast stream for high-volume ordered edit journals, terminal output or build logs. Those require dedicated queue/stream contracts and explicit overflow/resynchronization semantics.
