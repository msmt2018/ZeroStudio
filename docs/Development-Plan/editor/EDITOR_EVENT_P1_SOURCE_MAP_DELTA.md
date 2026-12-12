# Editor Core Source Map Delta — editor-event P1

> Date: 2026-12-12. This addendum records the `editor-event` increment merged into `main` by PR #617 and follow-up PR #620. Latest audited main HEAD: `5f7c27b1cac06b3b918391f276a6c170f7d429f4` (source inventory baseline `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`). It extends, but does not rewrite, the comprehensive source map.

## Architecture reconciliation

The editor-event component inside editor-runtime must not implement a second SharedFlow bus. The shared `:flow-event:flow-event-core` module owns generic delivery mechanics; `:editor-core:editor-runtime` owns the editor-domain component and thin adapter.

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

## Source status on main

The editor-event implementation is a logical component inside the consolidated `:editor-core:editor-runtime` Gradle project; there is no standalone `:editor-core:editor-event` project.

| Source path | Status | Responsibility |
|---|---|---|
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt` | SOURCE | Immutable typed editor-domain payloads implementing Flow Event's `Event` marker. |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventBus.kt` | SOURCE | Editor-facing publish/collect/subscribe contract using Flow Event delivery and envelope types. |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHub.kt` | SOURCE | Adapter over core publisher/subscriber; facade-local managed subscription registry and document scope helpers. |
| `editor-core/editor-runtime/src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` | TEST SOURCE | Core envelope integration, scope isolation, facade close ownership, managed subscription and payload validation. |

## Dependency and integration rules

- `editor-runtime` exports `:flow-event:flow-event-core` because its editor-event public API exposes core delivery, envelope, scope and subscription types.
- The facade must not instantiate or close an application-level bus implicitly. The host injects the shared `EventPublisher`/`EventSubscriber` implementation.
- `EditorEventHub.close()` cancels only subscriptions registered by that facade. The owner of a Flow Event scope releases its sequence metadata only after all publishers and subscriptions for that scope have stopped.
- Document changes publish only after the authoritative document transaction commits. The event's `DocumentVersion` must identify that committed version.
- `EditorSession.stateFlow` remains the canonical conflated state stream; no duplicate `EditorStateStream` is introduced.

## Acceptance and remaining work

- Three production source files and one test source file are present on main; BUILD and UNIT_TEST remain unverified.
- Runtime producers in `document-model` and `editor-model` are not wired yet.
- Add workspace/project/session scope factories only when their owning model contracts are implemented.
- Do not use the generic broadcast stream for high-volume ordered edit journals, terminal output or build logs. Those require dedicated queue/stream contracts and explicit overflow/resynchronization semantics.


## Main merge reconciliation — 2026-12-12

The P1 adapter is merged and is no longer a pending feature branch. PR #617 merged the typed editor Flow adapter; PR #620 merged the Flow Event mainline correction. Current main contains EditorDomainEvent, EditorEventBus, EditorEventHub and EditorEventHubTest.

The remaining integration gap is unchanged: document-model/editor-model producers are not wired. The document transaction owner must publish DocumentChanged only after commit success and after releasing the transaction lock. Do not introduce a second event bus or duplicate EditorSession.stateFlow.


## Latest main reconciliation — 2026-12-12

- Current main HEAD: `5f7c27b1cac06b3b918391f276a6c170f7d429f4`; source inventory baseline: `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`.
- The adapter remains 3 production Kotlin files + 1 test Kotlin file under `editor-core/editor-runtime/src/`; it is part of the consolidated runtime project, not a separate Gradle module.
- `editor-runtime/build.gradle.kts` exports `:flow-event:flow-event-core`.
- Producer/session wiring remains pending. The adapter must publish DocumentChanged only after authoritative transaction commit; `EditorSession.stateFlow` remains the canonical cursor/selection/viewport state stream.
- Flow Event Core #322 and Editor Core/Flow Event validation #846 both failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence` declarations; tests did not run. APK #3352 is in progress. Tests did not run; BUILD and UNIT_TEST remain unverified.
- Target tasks: `:editor-core:editor-runtime:compileDebugKotlin` and `:editor-core:editor-runtime:testDebugUnitTest`.

