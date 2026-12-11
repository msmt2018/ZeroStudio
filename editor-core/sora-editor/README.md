# Sora Editor Adapter

This module integrates the Sora Editor source provided by `composite-builds/build-deps/editor` and exposes audited adapters over ZeroStudio's editor-api contracts.

## Ownership and dependency direction

- `:editor-core:sora-editor` depends on `:editor-core:editor-api`.
- `:editor-core:editor-compose` depends on both modules and hosts the real `io.github.rosemoe.sora.widget.CodeEditor` through Compose `AndroidView`.
- The public widget configuration contract is defined in `editor-api`; the concrete Sora view type is exposed only from the Sora-backed Compose integration.
- Do not copy or fork another editor implementation. Do not recreate Sora's text renderer, cursor/selection model, IME pipeline, keyboard dispatch, completion, search or undo/redo behavior.

## Sora source and build

The upstream-derived Sora source is maintained in `composite-builds/build-deps/editor` and consumed through the existing composite-build substitution:

`com.zerostudio.idea.build:editor`

Do not duplicate Sora source or build definitions in this module.

## Large-document constraint

Sora's `Content` / `ContentReference` path is not the authoritative document store for ZeroStudio's 100 MiB target. Piece Tree and the 64-bit, versioned ZeroStudio document API remain authoritative. Use the existing version-bound `SoraContentWindow` projection and bounded snapshots; do not flatten a complete large document into a String or pass it as `initialText` to the Compose host. Sora's local Content is a disposable view projection, not the persistence source.

## Current adapters

- `SoraContentWindow` transfers ownership of an immutable `DocumentSnapshot` lease, reads at most the configured bounded window, creates a disposable Sora `Content` projection, and builds the absolute UTF-8 line-start table from the same snapshot.
- Cursor mapping is pinned to the snapshot version and rejects stale coordinates.
- `SoraLanguageFeatureAdapter` reuses supported indentation, newline-handler and symbol-pair declarations against bounded Content windows.
- The Compose module hosts Sora's actual CodeEditor View. It does not duplicate Sora's widget behavior.

Sora features that require full-document materialization or incompatible coordinate widths must remain disabled in large-file mode until a safe adapter exists. A wrapper does not make the underlying Sora Content model 64-bit or paged.

## Verification

Source presence is not a build result. Run the editor-core validation workflow and report Gradle compilation, unit tests, Android instrumentation and 100 MiB device tests separately.
