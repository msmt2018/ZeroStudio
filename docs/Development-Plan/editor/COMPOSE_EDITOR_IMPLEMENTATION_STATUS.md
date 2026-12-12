# Compose Editor Implementation Status

**Historical implementation baseline:** `feat/compose-editor-api`  
**Pull request:** [#590](https://github.com/msmt2018/ZeroStudio/pull/590)  
**Status scope:** historical branch implementation notes; current main status is recorded in the final section below.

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
- Added `EditorLineIndex` for bounded-window logical line starts/ends, UTF-16 offset-to-line lookup, CRLF/LF/CR handling, global line-number bases and clamped viewport/overscan ranges. It uses primitive offset arrays to avoid per-line boxing. It is an immutable per-window index, not yet an incremental edit-maintained layout cache.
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
- Added `EditorLineIndexTest` for empty/trailing-newline documents, mixed line endings, surrogate-pair UTF-16 offsets, global line bases and viewport overscan clamping.

## 3. Explicit exclusions

- No Sora `CodeEditor` subclass.
- The final target forbids an AndroidView wrapper for the editor surface. The current main `editor-compose/SoraCodeEditor` integration still uses AndroidView as a transitional host; this is not an accepted final implementation.
- No Sora View renderer, View input pipeline or View lifecycle.
- No TextMate, Sora syntax-highlighting engine, `AnalyzeManager` or `StyleReceiver` integration.
- No full-document flattening for analysis or rendering.
- No Demo, Sample or placeholder-only implementation.

## 4. Current limitations — not yet complete

1. The current main `editor-compose/SoraCodeEditor` surface hosts Sora CodeEditor through AndroidView. A dedicated native Compose Canvas/DrawScope renderer and incremental edit-maintained line layout are not yet implemented. `EditorLineIndex` is a bounded-window index, not a complete layout engine.
2. Line-number gutter, current-line highlight, visual-row/soft-wrap mapping, scroll virtualization, folding, minimap and decoration layers are not yet wired. The new logical line index is the coordinate primitive for this work, not a rendered gutter.
3. The Piece Tree snapshot/window host has not yet been connected to `SoraContentCursorCoordinateMapper` with a version-matched line-start table.
4. Soft IME composing region, ExtractedText-equivalent behavior, selection/cursor synchronization and input command coordination remain incomplete.
5. The public multi-cursor model and edit planner exist, but actual Piece Tree delta rebasing and undo/redo cursor restoration remain to be integrated.
6. Symbol pair auto-insertion must preserve Sora's conditional pair policies; current implementation only exposes pair declarations.
7. No Android instrumentation or 100 MiB device regression result is recorded here.

## 5. Next implementation sequence

1. Complete lifecycle integration for the versioned Piece Tree window host: immutable snapshot lease, line-start offsets, bounded Sora Content creation, mapper refresh and stale-version rejection.
2. Build the Compose text-layout/viewport layer on `EditorLineIndex`: incremental line-index maintenance, visual-row mapping, Canvas rendering, gutter, current line, selection and scroll virtualization. Keep all caches bounded.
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


## 2026-12-11 architecture update — Sora CodeEditor Compose host

The earlier native-Compose BasicTextField implementation direction is superseded by the explicit production requirement to reuse the existing Sora widget rather than rebuild an editor control.

Implemented on branch feat/sora-codeeditor-compose-api:

- Added editor-api/widget/EditorWidgetConfiguration as the stable configuration contract.
- Added editor-compose/SoraCodeEditor, which hosts the actual io.github.rosemoe.sora.widget.CodeEditor through AndroidView.
- Added SoraCodeEditorState, a lifecycle-aware handle that exposes the actual Sora CodeEditor and delegates focus, text, selection, undo/redo and language operations directly to it.
- Mapped editable state, word wrap, line numbers, pinned line numbers, line-number panel, current-line/current-block/bracket highlighting, block-line controls, tab width, text sizing/scaling/letter spacing, line spacing, ligatures, cursor blink/animation, pinch scaling, scrollbars, non-printable painting flags, font features and input type to Sora public methods.
- Added API configuration validation tests.
- Removed the competing BasicTextField-based Compose editor and its dedicated state implementation/tests.
- Preserved the dependency direction editor-compose -> sora-editor -> editor-api; the CodeEditor-dependent wrapper cannot live inside editor-api without creating a Gradle cycle.

Large-file constraint remains unchanged: Piece Tree is authoritative; Sora receives only a bounded, version-bound Content projection. Passing a full 100 MiB document through initialText is prohibited.

Verification is pending. No Gradle compile, unit-test, instrumentation or 100 MiB device result is claimed until the corresponding workflow/device run completes. The new host is a real production wrapper around Sora, not a Demo/Sample implementation.


## 2026-12-12 main audit — current source reality

**Audited HEAD:** `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`.

The earlier branch history above must not be read as the current main implementation without this reconciliation:

- `:editor-core:editor-compose` contains `SoraCodeEditor.kt`, `SoraCodeEditorState.kt` and `EditorLineIndex.kt`; the Sora widget host uses AndroidView. It is a real transitional integration, but not the final native Compose rendering/input architecture.
- `:editor-core:sora-editor` provides the Sora language/input adapter boundary. It must not become the final editor UI renderer or leak Sora types into editor-api.
- `:editor-core:document-model` now has 5 production Kotlin files and 5 test Kotlin files on main. Public EditorDocument owner migration and snapshot lease wiring are still pending.
- `:editor-core:editor-event` now has 3 production Kotlin files and 1 test Kotlin file on main. It adapts the shared Flow Event core; document/session producers remain unwired.
- The main Build Android APK #3313 run failed at `:editor-core:sora-editor:compileDebugKotlin` with unresolved `collection`, `IntSet`, `MutableIntList` and `R` references. No Android instrumentation or APK artifacts were produced.
- Native Compose input/IME, incremental visual layout, Canvas rendering, gutter/folding/decorations, and 100 MiB device validation remain outstanding.

This status supersedes any older branch label or claim in this file when assessing current main.
