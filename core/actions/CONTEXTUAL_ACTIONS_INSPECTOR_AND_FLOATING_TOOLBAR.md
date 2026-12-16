# Contextual Actions, Action Inspector and Floating Selection Toolbar

## Scope

This implementation extends the existing Unified Actions architecture. It does not create a second
Action registry, dispatcher, task owner, editor selection model or action execution pipeline.

The feature is split across three boundaries:

- Core: typed semantic context, optional ActionTree diagnostic traces, task timing metadata and
  pluggable contextual recommenders.
- Compose: selection-anchored Material 3 floating toolbar, recommendation state adapter and
  responsive overflow.
- Debug Compose variant: read-only Action Inspector overlay. Its source is under
  `src/debug/kotlin` and is not compiled into the release variant of this Android library.

## 1. Action Inspector

### Data sources

The inspector combines three authoritative sources:

1. `ActionContext`: immutable active context and semantic-slot snapshot.
2. `ActionTreeSnapshot`: visible renderer tree plus optional diagnostics captured by the resolver.
3. `ActionTaskRegistry` and `ActionDispatcher.events`: task StateFlows are authoritative for
   status/progress; dispatcher events are best-effort lifecycle notifications.

The overlay has four tabs:

- Context: context identity/revision, project/session/language/file, document metadata, directional
  selection byte range, generic attributes and typed semantic slots.
- Action Tree: tree/context/registry revisions, visible roots, all source-node diagnostic records,
  evaluation failures and dynamic-group failures.
- Tasks: active/queued counts, retained task history, queue wait and execution durations, progress.
- Events: bounded recent dispatcher lifecycle events, including admission rejections.

The inspector is observational only. It does not invoke, cancel, retry or mutate an Action.

### Hidden-node diagnostics

Normal Action renderers must continue to consume only the resolved visible nodes. The resolver can
optionally capture `ActionTreeNodeDiagnostic` records for the original expanded tree. A record
contains stable node/action IDs, type, parent, depth, visibility, effective enabled state and
structured reason codes.

Reason codes cover unregistered actions, evaluation failures, handler-hidden actions,
handler-disabled actions, busy actions, parent-group visibility/enabled propagation, group
visibility/enabled policies, empty submenus and dynamic-group failures.

Use `captureDiagnostics = true` only when the inspector is mounted. Diagnostic-enabled resolution
bypasses the normal snapshot cache so a cached non-diagnostic tree cannot be returned by mistake.
The default remains `false`; normal rendering does not pay the trace-allocation cost.

### Task timing

`ActionTaskSnapshot.startedAt` and `completedAt` are written by the task state machine. Queue wait
is `startedAt - createdAt`; execution time is `completedAt - startedAt`. The Inspector must not
derive task status from the event stream because event delivery is bounded and best-effort.

Dispatcher admission capacity rejection now emits an explicit `ActionExecutionEvent.Rejected`
record. The synchronous `ActionDispatchResult` remains the immediate dispatch result.

### Debug-only packaging

`ActionInspectorOverlay.kt` is located in
`core/actions/compose/src/debug/kotlin`. Android Gradle selects that source set for the debug
variant only. Release variant compilation does not include this overlay source. The production
Core diagnostic model remains opt-in and framework-independent.

## 2. Structured semantic ActionContext

`ActionContext.semantic` is an immutable `ActionSemanticContext` keyed by
`ActionSemanticSlotKey`. The initial standard slots are:

| Slot | Contract |
|---|---|
| `SELECTION_RANGE` | Document/version-bound UTF-8 byte range and optional line range |
| `DIAGNOSTIC_ERROR` | Bounded diagnostic code/message/severity/source and optional byte range |
| `AST_NODE_TYPE` | Language, parser node type, named-node flag and optional field |
| `GIT_DIFF_HUNK` | Base/target revisions, old/new line ranges, change kind and optional path |

Semantic slots contain metadata only. They must not retain parser/editor/Git/UI objects, selected
source text or complete diff patches. Selection and diagnostic byte ranges are validated against
the enclosing document identity, version and byte length.

Generic `ActionContext.attributes` remains available for non-standard host metadata. Typed
semantic slots are preferred when a value has cross-provider meaning and should be consumed by
multiple recommenders.

## 3. Contextual recommendation pipeline

Core defines:

- `ActionRecommender`: host/provider implementation that scores existing candidate actions.
- `ActionRecommendationRequest`: immutable context and bounded candidate definitions.
- `ActionRecommendation`: action ID, normalized score, reason code, explanation and recommender ID.
- `ActionRecommendationResolver`: bounded parallel execution, per-recommender timeout,
  cancellation propagation, candidate validation, duplicate-score merge and deterministic ranking.
- `ActionRecommendationSnapshot`: result bound to the exact Context ID/revision.

The recommender does not execute actions. It only returns ranking metadata. The existing
ActionDispatcher remains the sole execution authority.

A deterministic `SemanticActionRecommender` supplies a local baseline for quick-fix/AI-fix, AST refactoring, Git hunk and selection actions using stable Action IDs/keywords. AI-backed recommenders are supplied by the host or a connected provider. Core deliberately does
not embed model credentials, network clients or provider-specific AI SDKs. Hosts must apply consent,
privacy, source-code minimization and provider policy before sending context to an AI service.
The standard API passes semantic metadata and action definitions, not selected source text.

Compose exposes `rememberActionRecommendations(context, snapshot, recommenders)`. It cancels
superseded calculations and rejects results when the context and tree revisions do not match.

## 4. ActionFloatingToolbar

`ActionFloatingToolbar` composes the existing `ActionSelectionToolbar` Action surface in a
Material 3 `HorizontalFloatingToolbar` container through `FloatingSelectionToolbarTemplate`.

The editor host supplies:

- the exact immutable `ActionTreeSnapshot`;
- selection anchor rectangle in the overlay root's local pixel coordinate space;
- viewport rectangle in the same coordinate space;
- overflow expansion state and callback;
- original Action dispatch callback;
- optional `ActionRecommendationSnapshot` and icon resolver.

The renderer:

- filters to `ActionSurface.SELECTION_TOOLBAR`;
- promotes recommended actions only when recommendation Context ID/revision and optional tree/registry revisions match the displayed snapshot;
- uses Action priority and stable node identity as deterministic tie breakers;
- displays up to `maxVisibleActions` icon actions;
- moves remaining actions into a controlled overflow menu;
- dispatches the original resolved Action node, without creating or copying Action definitions.

The positioner prefers above-selection placement, falls below near the top edge, clamps to safe
viewport insets and rejects anchors outside the visible viewport. It never infers pixel geometry
from UTF-8 offsets; the editor layout engine must provide the geometry.

## 5. Source map

### Core
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/context/ActionSemanticContext.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/context/ActionContext.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/recommendation/ActionRecommender.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/tree/ActionTreeDiagnostics.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/tree/ActionTreeSnapshot.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/tree/ActionTreeResolver.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/task/ActionTask.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/execution/ActionExecutionEvent.kt`
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/execution/ActionDispatcher.kt`

### Compose
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionFloatingToolbar.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarTemplate.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/templates/menu/FloatingSelectionToolbarPositioner.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/recommendation/rememberActionRecommendations.kt`

### Editor integration
- `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionContextFactory.kt`
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorFloatingSelectionToolbar.kt`
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSurfaceHost.kt`
- `editor-core/editor-presentation/src/main/kotlin/com/zerostudio/idea/editor/presentation/rendering/EditorSelectionAnchorGeometryMapper.kt`

### Debug only
- `core/actions/compose/src/debug/kotlin/com/zerostudio/idea/actions/compose/inspector/ActionInspectorOverlay.kt`
- `editor-core/editor-core/src/debug/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionInspectorOverlay.kt`

## 6. Verification gates

Source registration and the presence of tests are not equivalent to a passing build. Before marking
this feature complete, run and inspect the exact-head Actions Core Validation workflow:

- Core JVM tests, including semantic context, recommendation resolver and diagnostic trace tests.
- Compose debug/release library compilation.
- Compose Android instrumentation source compilation, including floating-toolbar and catalog tests.
- Confirm the debug overlay is absent from the release variant.
- Run the instrumentation tests on an emulator/device to verify layout, popup anchoring, touch target,
  font scaling, TalkBack and window-inset behavior.

The editor integration must additionally provide real selection geometry and mount the debug overlay
only from a debug editor host. This repository change supplies the reusable component and contracts;
it does not fabricate an EditorEngine geometry provider.
