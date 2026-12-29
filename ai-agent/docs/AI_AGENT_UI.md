# ZeroStudio AI Agent UI

## 1. Design direction

Professional IDE interaction: dense but readable, task-focused, predictable and consistent with ZeroStudio's existing Compose design system. The UI is a projection of Agent state; it does not own execution state or tool processes.

## 2. Primary surfaces

- Agent workspace: conversation, task input, model/agent profile and workspace binding.
- Plan panel: ordered steps, status, dependencies and replanning history.
- Activity timeline: model turns, tool calls, approvals, command output, build results and verification evidence.
- Diff review: side-by-side or unified diff, changed-file list, apply/reject controls and provenance.
- Terminal panel: stream from the Agent-owned Terminal Runtime session, with command identity and exit status.
- Context inspector: files, symbols, project metadata, skills and memory included in the current request.
- Tool/skill manager: installed, available, disabled and permission-limited capabilities.
- Run controls: pause, resume, cancel, retry failed step and inspect trace.
- Settings: provider/model, reasoning controls, budgets, policy profiles, sandbox and retention.

## 3. Interaction requirements

- Render loading, empty, error, waiting-for-approval, running, paused, cancelled and completed states.
- Tool calls show name, purpose, normalized arguments, risk, approval state, duration and bounded output.
- Destructive actions require a clear confirmation showing exact targets.
- File edits show a diff before application when approval is required.
- Long output is virtualized and can be expanded; do not flood the conversation transcript.
- The user can cancel a run and see cancellation acknowledgement from the actual owner.
- Preserve state across navigation and process recreation using persisted run IDs.
- Accessibility semantics, keyboard navigation, large font scaling and responsive window layouts are mandatory.

## 4. Visual system

Use ZeroStudio's shared Material 3 theme and Design Tokens. Do not hardcode colors, typography, dimensions or corner radii in individual Agent components. Support light/dark themes, dynamic color where enabled, reduced motion and WCAG AA contrast for text.

## 5. UI state contract

The UI consumes a StateFlow/observable facade snapshot and an ordered event stream. It sends commands such as start, approve, reject, pause, resume and cancel. It never invokes tools directly and never starts terminal processes itself.
