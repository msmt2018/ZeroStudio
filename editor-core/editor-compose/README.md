# Editor Compose

This module is the production Jetpack Compose host for the existing Sora `CodeEditor` widget.

## Public entry point

`SoraCodeEditor` creates and hosts `io.github.rosemoe.sora.widget.CodeEditor` with Compose's `AndroidView`. It does not implement a second editor, text renderer, cursor, selection system, IME pipeline, keyboard dispatcher, completion engine, search engine, or undo manager.

The widget configuration contract lives in `:editor-core:editor-api` as `EditorWidgetConfiguration`. The concrete Sora integration lives here because the Sora adapter already depends on editor-api; putting the Sora dependency back into editor-api would create a Gradle dependency cycle.

## Ownership

- Sora owns the editor View, text editing behavior, rendering, selection, cursor, IME, keyboard, search, completion components, and its own local undo/redo behavior.
- The host owns the language/provider instances and must configure their lifecycle explicitly.
- Compose owns only the AndroidView hosting boundary and forwards configuration changes.
- The editor view must not be retained after `onEditorDisposed`.
- `initialText` is intended for bounded standalone content only. This wrapper does not yet provide bidirectional Sora Content-to-Piece Tree edit transactions, cursor rebasing or Piece Tree history delegation. Do not enable 100 MiB editing through this host until that bridge is implemented and validated. Never flatten a 100 MiB document into a String for this widget.

## Configuration

`EditorWidgetConfiguration` maps supported editor settings to Sora's public CodeEditor API. Unsupported features are not simulated by Compose. Add a configuration property only when it maps to a real Sora API or to an explicit ZeroStudio adapter contract.
