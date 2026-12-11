# Sora Editor Adapter

This module is the integration boundary between ZeroStudio's new editor API and the Sora Editor dependency provided by `composite-builds/build-deps/editor`.

## Hard boundary

- Do not subclass `io.github.rosemoe.sora.widget.CodeEditor`.
- Do not embed `CodeEditor` with `AndroidView`.
- Do not expose Sora types from `editor-api` or from ZeroStudio's public Compose editor API.
- Do not use Sora's View renderer, View input pipeline, or View lifecycle as the Compose control implementation.
- Compose owns the editor surface, text layout, rendering, focus, IME integration, selection handles, gestures, toolbars and accessibility.
- This module may adapt Sora language/analyzer/formatter/completion primitives where they can be called against bounded document snapshots and versioned ranges.

## Sora source and build

The upstream-derived Sora source is maintained in `composite-builds/build-deps/editor` and consumed through the existing composite-build substitution:

`com.zerostudio.idea.build:editor`

Do not duplicate Sora source or build definitions in this module.

## Capability audit

Sora's `Language` contract exposes an analyzer, worker-thread completion, indentation behavior, formatter, symbol-pair matching, newline handlers and optional quick-quote handling. These are language-service primitives, not a Compose editor widget. Sora's `CodeEditor` adds View-bound editing/rendering, cursor/selection presentation, editor components, search UI, theme plumbing and lifecycle behavior; those must be reimplemented or adapted through ZeroStudio contracts.

The Xed-Editor `Editor.kt` reference is useful as a feature inventory: settings, theme mapping, TextMate/LSP language configuration, completion, text actions, selected-text access and URL-aware word selection. Its `CodeEditor` subclassing strategy is explicitly not adopted.

## Large-document constraint

Sora's `Content` / `ContentReference` path uses line/column-oriented APIs and must not silently become the authoritative store for ZeroStudio's 100 MiB target. The authoritative document remains the 64-bit, versioned ZeroStudio document API backed by Piece Tree storage, bounded paging and streaming I/O. Sora adapters must operate on bounded snapshots/windows, carry document versions, and reject stale results. A Sora feature that requires whole-document materialization or incompatible offsets must be disabled in large-file mode until a safe adapter exists.

## Current status

The version-bound single-cursor bridge is implemented and unit-tested. The bounded language-editing adapter now reuses Sora indentation deltas, newline handlers and symbol-pair declarations without invoking `AnalyzeManager`, `StyleReceiver`, completion, formatter or syntax-highlighting engines. `editor-compose` consumes this adapter for hardware Enter/Tab behavior and commits the resulting replacement through `ComposeEditorState` and the authoritative `EditorDocument` transaction path.

The Compose control remains a native Compose surface. It does not host a Sora View or use Sora's renderer/input pipeline. The Sora newline handler receives null styles; handlers that require syntax styles are intentionally not activated by this bridge and need a ZeroStudio-native implementation.

The concrete Piece Tree snapshot/window mapper, Android instrumentation, IME composition integration, multi-cursor runtime integration and 100 MiB device regression coverage remain outstanding. Source presence and unit-test additions do not establish that Gradle compilation or tests have passed.

## Cursor adapter

`SoraCursorAdapter` composes Sora's final `io.github.rosemoe.sora.text.Cursor` and maps its local UTF-16 line/column positions through a version-bound `SoraCursorCoordinateMapper` into ZeroStudio's 64-bit UTF-8 byte offsets.

The adapter preserves Sora's left/right selection direction and rejects stale mapper versions. Sora does not expose ZeroStudio's visual upstream/downstream affinity, so reads use the explicit downstream default and writes do not round-trip that visual-only property. It is intentionally limited to one cursor in a bounded Sora `Content` window. It does not expose Sora types through `editor-api`, does not make Sora `Content` authoritative, and does not claim Sora multi-cursor support. The native `EditorCursorSet` remains the owner of all ZeroStudio cursors; only the primary cursor can be mirrored to Sora's single-cursor API.

Unit tests cover LTR/RTL selection mapping, reverse mapping and stale-version rejection. The concrete `SoraContentCursorCoordinateMapper` maps directly against Sora's existing `Content` lines and a defensive copy of absolute UTF-8 line-start offsets supplied by the authoritative document coordinate index. It converts UTF-16 columns to UTF-8 byte offsets with Unicode-scalar boundary checks, rejects offsets inside line terminators, and detects mutation of the borrowed Sora `Content`. The host must still obtain the line-start table from the exact Piece Tree snapshot/window and rebuild the mapper when that document version changes; the adapter never derives global offsets from Sora's 32-bit character indices.
