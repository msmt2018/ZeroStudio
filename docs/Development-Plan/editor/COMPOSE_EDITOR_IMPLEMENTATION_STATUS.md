# Compose Editor Implementation Status

**Branch:** `feat/compose-editor-api`  
**Pull request:** [#590](https://github.com/msmt2018/ZeroStudio/pull/590)  
**Status commit:** maintained with the active `feat/compose-editor-api` implementation commits.

This file records implemented production code and remaining integration work. It is not a feature-completion claim. Gradle/CI/device status must be checked against the exact branch head.

## 1. Reference-source audit

### Xed-Editor `core/main/.../Editor.kt`

The specified Xed revision provides a useful behavior inventory:

- Material 3 color-role and selection-color mapping.
- Font/settings application, line numbers, sticky scroll, cursor animation, wrapping, line spacing and whitespace rendering.
- EditorConfig indentation, tab width, EOL, final newline and trailing-whitespace behavior.
- Language configuration, completion, editor text actions, selected-text access and URL-aware word selection.

Its implementation subclasses Sora `CodeEditor`, configures TextMate and patches Sora theme objects. That implementation strategy is not used. ZeroStudio keeps the feature requirements but owns the rendering/input/UI in native Compose and does not use TextMate or Sora highlighting engines.

### ZeroStudio `core/git/.../MyCodeEditor.kt`

The Git module's `MyCodeEditor` is coupled to:

- `TextMateLanguage`, `PLScope`, `TextMateUtil` and `MyEditorStyleReceiver`.
- Theme/style result caches and mutable editor-state identifiers.
- A full-document `editorState.getAllText()` call before language analysis.
- Legacy file state, application context, memory-pressure cleanup and shared UI state.

The style receiver also deep-copies and caches Sora `Styles` for legacy text-field state. This is not a safe large-document editor core: the whole-text analysis path conflicts with the 100 MiB bounded-window requirement, and the style/cache lifecycle is coupled to the legacy Git UI. These files are used as behavior references only; they are not copied into `editor-core`.

## 2. Implemented production code

### Authoritative document and bounded editor state

- Piece Tree remains the only authoritative document store.
- `ComposeEditorState` materializes one UTF-8 bounded window (128 KiB default, 512 KiB maximum).
- Local Compose UTF-16 indices are translated to document UTF-8 byte offsets through the current immutable snapshot and expected document version.
- Selection replacement commits through `EditorDocument.apply(EditTransaction)`; it validates replacement UTF-16, selection boundaries, surrogate pairs and CRLF boundaries.
- Undo, redo, save, bounded window navigation and hardware keyboard history shortcuts are document-backed.
- Rapid input commits are serialized; stale versions are rejected/refreshed instead of partially applying an edit.

### Sora language feature adapter

- Added platform-neutral `EditorLanguageInputFeatures`, `EditorSymbolPair` and `EditorNewlineEdit` in `editor-api`.
- Added `SoraLanguageFeatureAdapter` in `sora-editor`.
- The adapter reuses Sora indentation deltas, newline handlers and symbol-pair declarations against bounded `Content` windows.
- It does not invoke `AnalyzeManager`, `StyleReceiver`, completion, formatter or any syntax-highlighting engine.
- Newline handlers receive null styles. Handlers that require style analysis are not enabled by this adapter.
- The adapter borrows the Sora `Language`; the host owns its lifecycle.
- `editor-compose` consumes only the neutral editor-api interface. Its public API and Gradle dependencies do not expose or depend on Sora implementation types.
- Hardware Enter delegates to the optional language newline provider. Tab inserts a tab or configured spaces. All edits still commit through the Piece Tree document transaction.
- Symbol-pair rules are exposed, but automatic pair insertion is intentionally not wired until Sora's conditional `SymbolPairEx` policy can be preserved safely.

### Tests added

- Sora single-character and multi-character pair lookup.
- Sora no-op pair filtering.
- Indentation delegation and tab preference.
- Newline handler invocation using a bounded text window.
- Window-size enforcement and surrogate-boundary rejection.
- Added `SoraContentWindow` tests for Unicode/CRLF cursor mapping, version pinning, lease closure and compatibility-window budget enforcement.
- Fixed invalid-window-budget cleanup so every factory failure path releases the transferred snapshot lease.
- Added a regression test for an out-of-document window start to verify that this failure also releases the transferred lease.\n- Existing Compose state tests continue to cover replacement-range and surrogate-boundary calculations.

## 3. Explicit exclusions

- No Sora `CodeEditor` subclass.
- No `AndroidView` wrapper.
- No Sora View renderer, View input pipeline or View lifecycle.
- No TextMate, Sora syntax-highlighting engine, `AnalyzeManager` or `StyleReceiver` integration.
- No full-document flattening for analysis or rendering.
- No Demo, Sample or placeholder-only implementation.

## 4. Current limitations — not yet complete

1. Compose surface is currently based on Compose text input; a dedicated Canvas/DrawScope text renderer and incremental line layout are not yet implemented.
2. Line-number gutter, current-line highlight, visual-row/soft-wrap mapping, scroll virtualization, folding, minimap and decoration layers are not yet wired.
3. The Piece Tree snapshot/window host has not yet been connected to `SoraContentCursorCoordinateMapper` with a version-matched line-start table.
4. Soft IME composing region, ExtractedText-equivalent behavior, selection/cursor synchronization and input command coordination remain incomplete.
5. The public multi-cursor model and edit planner exist, but actual Piece Tree delta rebasing and undo/redo cursor restoration remain to be integrated.
6. Symbol pair auto-insertion must preserve Sora's conditional pair policies; current implementation only exposes pair declarations.
7. No Android instrumentation or 100 MiB device regression result is recorded here.

## 5. Next implementation sequence

1. Implement the versioned Piece Tree window host: immutable snapshot lease, line-start offsets, bounded Sora Content creation, mapper refresh and stale-version rejection.
2. Build the Compose text-layout/viewport layer: incremental line measurement, visible-row mapping, Canvas rendering, gutter, current line, selection and scroll virtualization. Keep all caches bounded.
3. Implement the IME/input coordinator: composing region, selection/cursor mapping, hardware key dispatch, newline/tab/pair behavior and transaction serialization.
4. Connect multi-cursor transactions to Piece Tree edit deltas, cursor rebasing, undo/redo restoration and collision tests.
5. Integrate the local Windbell TSH provider through versioned bounded ranges; do not introduce TextMate or Sora highlighting.
6. Add stress tests for multi-page navigation, 100 MiB files, long lines, Unicode, mixed line endings, rapid input, save races and stale async results.
7. Run the exact editor validation workflow and Android instrumentation; report only observed results.

## 6. Verification record

After the bounded Sora window host commit, the GitHub connector returned no push workflow run associated with that commit. Therefore:

- Source files and tests have been committed.
- Gradle compilation is **not verified**.
- Unit tests are **not verified as passing**.
- Android instrumentation, 100 MiB memory/performance and device behavior are **not verified**.
- PR #590 still reports a dirty merge state; this work did not merge or force-push the branch.

The validation workflow is `.github/workflows/editor-core-validation.yml`. It includes editor-api, editor-compose, sora-editor, editor-analysis, document storage/paging and LSP4J verification tasks.
