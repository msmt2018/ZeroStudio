# AI Agent Compose UI

This is the presentation-only Jetpack Compose Material 3 module for the embedded ZeroStudio
Agent Workbench. It is not an independent application and does not own provider credentials,
workspace services, tool execution, permission policy, or runtime lifecycle.

## Current vertical slice

- `AgentWorkbenchScreen` provides the compact embedded AI Chat panel: IDE host context bar,
  static panel header, message timeline, streaming/loading feedback, error state, and a fixed
  composite composer.
- `AgentWorkbenchUiState` and `AgentWorkbenchMessage` are immutable presentation contracts.
  The host maps Agent API snapshots/events into these models.
- Agent mode and thinking-depth selectors are presentation choices only. They do not grant
  capabilities or alter the permission gate.
- `AgentWorkbenchTheme` maps the Zinc & Amber design palette to Material 3 color roles and
  typography. Component dimensions are centralized in `AgentWorkbenchDimensions`.

## Host integration contract

The IDE host owns the session and constructs `AgentApplicationDependencies` only after its
provider gateway and feature adapters are ready. The host then opens an explicit session through
`IDEApplication.agentRuntimeSessionManager`, maps runtime events into
`AgentWorkbenchUiState`, and closes that session when its owning interaction ends.

This module intentionally does not instantiate a provider, create a database, call
`IDEApplication`, open a project, register tools, or start/recover an Agent runtime. UI callbacks
are events for the host to handle. Tool permissions remain enforced by
`AgentPermissionGate` regardless of the selected UI mode.

## Planned follow-up slices

1. Connect the panel to a host-owned ViewModel and the explicit Agent runtime session manager.
2. Map sequenced `AgentEventEnvelope` events into stable message, plan, approval, and run state.
3. Add review/diff presentation only after the host supplies a transactional editor change adapter.
4. Add the expanded adaptive workbench (navigation rail, sessions/worktrees, conversation, context
   inspector) without introducing compact-mode drawers or internal tab navigation.
5. Add Compose UI tests for state rendering, composer callbacks, accessibility targets, and
   dark/light contrast.

The current screen is the compact chat slice; the complete multi-panel workbench is not yet
implemented.


## Runtime event projection

`AgentWorkbenchEventReducer` is a pure projection from `AgentEventEnvelope` to
`AgentWorkbenchUiState`. It applies ordered run events, appends assistant deltas into one stable
message, tracks plan/step status, tool invocations, approval requests, usage, warnings, and terminal
summaries. Duplicate/out-of-order events are ignored. A sequence gap is fail-closed: the reducer
marks `hasSequenceGap`, blocks sending, and requires the host to reload a durable run snapshot
before accepting further events.

The UI state exposes the current run ID and last applied sequence so the host can reconnect without
guessing event position. Approval cards render decision controls only when the host supplies an
approval callback; the presentation layer never grants approval itself.

## IDE host integration

- `IdeAgentWorkbenchViewModel` owns a `StateFlow<AgentWorkbenchUiState>`, starts/observes/cancels
  runs, forwards approval decisions, and reloads snapshots after stream gaps.
- `IdeAgentWorkbenchSessionOwner` opens and closes one explicit runtime session through the
  application-level session manager.
- `IdeAgentWorkbenchRoute` binds the ViewModel callbacks to `AgentWorkbenchScreen`.

The host still supplies `AgentApplicationDependencies` and an `IdeAgentRunRequestFactory` with
validated workspace, provider, model, and permission-profile identifiers. The ViewModel borrows the
runtime component and never closes it; the feature owner must close its session when the interaction
ends. The route is an integration surface and must be mounted by the owning IDE feature screen.
