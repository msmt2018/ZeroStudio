# Sora Editor Adapter

This module is the integration boundary between ZeroStudio's new editor API and the Sora Editor dependency provided by `composite-builds/build-deps/editor`.

## Ownership and dependency direction

- `:editor-core:sora-editor` depends on `:editor-core:editor-api`.
- `:editor-core:editor-compose` depends on both modules and hosts the real `io.github.rosemoe.sora.widget.CodeEditor` through Compose `AndroidView`.
- `editor-api` defines the stable `EditorWidgetConfiguration`; the concrete Sora view is exposed only by the Sora-backed Compose integration.
- Do not copy or fork another editor implementation. Do not recreate Sora's text renderer, cursor/selection model, IME pipeline, keyboard dispatch, completion, search or undo/redo behavior.
- The CodeEditor-dependent wrapper remains in `editor-compose`; moving it into editor-api would reverse the dependency edge and create a Gradle cycle.

## Sora source and build

The upstream-derived Sora source is maintained in `composite-builds/build-deps/editor` and consumed through the existing composite-build substitution:

`com.zerostudio.idea.build:editor`

Do not duplicate Sora source or build definitions in this module.

## Capability audit

Sora's `Language` contract exposes an analyzer, worker-thread completion, indentation behavior, formatter, symbol-pair matching, newline handlers and optional quick-quote handling. These are language-service primitives, not a Compose editor widget. Sora's `CodeEditor` adds View-bound editing/rendering, cursor/selection presentation, editor components, search UI, theme plumbing and lifecycle behavior; those must be reimplemented or adapted through ZeroStudio contracts.

The Xed-Editor `Editor.kt` reference is useful as a feature inventory: settings, theme mapping, TextMate/LSP language configuration, completion, text actions, selected-text access and URL-aware word selection. Its `CodeEditor` subclassing strategy is explicitly not adopted. TextMate and Sora syntax-highlighting engines are not part of this implementation.

## Large-document constraint

Sora's `Content` / `ContentReference` path uses line/column-oriented APIs and must not silently become the authoritative store for ZeroStudio's 100 MiB target. The authoritative document remains the 64-bit, versioned ZeroStudio document API backed by Piece Tree storage, bounded paging and streaming I/O. Sora adapters must operate on bounded windows. `SoraContentWindow` currently provides a bounded, version-bound read projection and cursor mapping; it is not yet a bidirectional edit transaction bridge. Do not enable large-file editing through the Compose host until edits are version-checked and propagated to Piece Tree, cursor positions are rebased, and undo/redo is delegated to document history. Never flatten a complete large document into a String or pass it as `initialText`. A Sora feature that requires whole-document materialization or incompatible offsets must be disabled in large-file mode until a safe adapter exists.

## Current status

The version-bound single-cursor bridge is implemented and unit-tested. `SoraContentWindow` now transfers ownership of an immutable `DocumentSnapshot` lease, reads at most 512 KiB from a requested UTF-8 byte offset, creates a disposable Sora `Content` projection, and builds the absolute UTF-8 line-start table from that same snapshot. Its cursor mapper is pinned to the snapshot version; closing the window releases the lease. The Sora projection is never authoritative and must not be mutated as the source of document edits. The bounded `SoraLanguageFeatureAdapter` implements the platform-neutral `EditorLanguageInputFeatures` contract from `editor-api`. It reuses Sora indentation deltas, newline handlers and symbol-pair declarations without invoking `AnalyzeManager`, `StyleReceiver`, completion, formatter or syntax-highlighting engines.

`editor-compose` depends on `editor-api`, `sora-editor` and Compose. It hosts the actual CodeEditor View and exposes the Sora instance through SoraCodeEditorState. The wrapper does not yet bridge edits from Sora Content back into Piece Tree; large-file editing remains gated until that transaction path is implemented.

The Sora newline handler receives null styles; handlers that require syntax styles are intentionally not activated by this bridge and need a ZeroStudio-native implementation. Symbol-pair rules are exposed through the neutral contract but are not yet auto-applied by Compose because Sora's conditional `SymbolPairEx` policy requires additional safe adaptation.

The Compose control hosts the actual Sora CodeEditor View. It does not implement a parallel text renderer or input pipeline. The concrete Piece Tree snapshot/window mapper, Android instrumentation, IME composition integration, multi-cursor runtime integration and 100 MiB device regression coverage remain outstanding. Source presence and unit-test additions do not establish that Gradle compilation or tests have passed.

## Cursor adapter

`SoraCursorAdapter` composes Sora's final `io.github.rosemoe.sora.text.Cursor` and maps its local UTF-16 line/column positions through a version-bound `SoraCursorCoordinateMapper` into ZeroStudio's 64-bit UTF-8 byte offsets.

The adapter preserves Sora's left/right selection direction and rejects stale mapper versions. Sora does not expose ZeroStudio's visual upstream/downstream affinity, so reads use the explicit downstream default and writes do not round-trip that visual-only property. It is intentionally limited to one cursor in a bounded Sora `Content` window. It does not make Sora `Content` authoritative, and does not claim Sora multi-cursor support. The native `EditorCursorSet` remains the owner of all ZeroStudio cursors; only the primary cursor can be mirrored to Sora's single-cursor API.

Unit tests cover LTR/RTL selection mapping, reverse mapping and stale-version rejection. The concrete `SoraContentCursorCoordinateMapper` maps directly against Sora's existing `Content` lines and a defensive copy of absolute UTF-8 line-start offsets supplied by the authoritative document coordinate index. It converts UTF-16 columns to UTF-8 byte offsets with Unicode-scalar boundary checks, rejects offsets inside line terminators, and detects mutation of the borrowed Sora `Content`. The host must rebuild the mapper when the document version or bounded window changes; `SoraContentWindow` now performs that snapshot-consistent construction. The adapter never derives global offsets from Sora's 32-bit character indices.
