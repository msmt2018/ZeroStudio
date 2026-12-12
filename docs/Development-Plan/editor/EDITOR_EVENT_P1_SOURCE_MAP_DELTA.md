# Editor Core Source Map Delta — editor-event P1

> Date: 2026-12-12. This addendum is authoritative for the `editor-event` implementation increment on branch `feat/editor-event-p1-typed-flow-runtime`. It extends, but does not rewrite, the comprehensive source map.

## Map reconciliation

The comprehensive map's section `19. editor-event` previously described the module as scaffold-only and planned `EditorEventBus.kt`, `EditorEventHub.kt`, and `EditorStateStream.kt`. The following production files are now present on this branch:

| Source path | Status | Responsibility |
|---|---|---|
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDomainEvent.kt` | SOURCE | Immutable typed event payload and validated envelope model; an explicit extension to the planned list because the event bus requires stable payload definitions. |
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventBus.kt` | SOURCE | Public suspend/non-suspend publishing and hot/cold Flow subscription contract. |
| `editor-core/editor-event/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHub.kt` | SOURCE | Bounded SharedFlow runtime, atomic sequence allocation, document filtering and close admission semantics. |
| `editor-core/editor-event/src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt` | TEST SOURCE | Envelope progression, document filter, closed admission and model validation coverage. |

`EditorStateStream.kt` remains NEW / not implemented. It must remain distinct from the event bus and must not duplicate `EditorSession.stateFlow` without a clearly defined owner/integration contract.

## Acceptance and remaining work

- Gradle dependencies now include `:editor-core:editor-api`, `libs.kotlinx.coroutines.core`, and JUnit.
- No BUILD or UNIT_TEST status is assigned until CI runs on the exact branch head.
- Runtime wiring from document/session commit notifications is not yet implemented; producers must publish only after committed state transitions.
- Next source-map-aligned work: review whether the `EditorSession.stateFlow` contract makes `EditorStateStream.kt` redundant, then implement the typed subscription registry / subscriber lifecycle semantics required by the development plan. Do not add a duplicate state store.
