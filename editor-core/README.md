> **Main 分支审计更新（2026-12-12）**：当前 main 已实际收敛为 11 个 Gradle project。最新源码数量、当前模块路径、未实现模块和 exact-head CI 状态以 [main 分支源码审计](../docs/Development-Plan/editor/MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为准。此前“迁移分支/尚未落 main”的历史描述不再适用于当前 main；模块收敛不代表功能或设备验收完成。

# Editor Core

ZeroStudio's new editor is organized as **11 Android Library modules**. The module consolidation preserves package names and implementation boundaries while reducing Gradle project overhead.

The root-level `editor/` directory is deprecated historical material and is not a source of implementation code for this architecture.

## Active modules

The 11-module consolidation is now physically present on main. The remaining phases refer to implementation and acceptance work, not pending directory migration:

| Active module | Responsibility |
| --- | --- |
| `editor-api` | Stable public contracts. No Compose, Android View, Sora or parser-native implementation dependency. |
| `document-engine` | Logical document model, transactions, revision/snapshot leases and the authoritative Piece Tree implementation. The original `x.github.module.piecetable` package is preserved. |
| `document-paging` | Page index, bounded fragment/window cache and paged-document session state machine. Pages are not independent documents. |
| `document-io` | Streaming document I/O boundary and recovery-related sources. |
| `editor-runtime` | Editor model, typed events, commands and input contracts/adapters. Uses the shared Flow Event core rather than introducing another event bus. |
| `editor-presentation` | Layout, viewport, rendering and decoration sources. |
| `editor-tools` | Search and diff sources consuming versioned document snapshots. |
| `editor-language` | Language contracts, ATS/TSH, Tree-sitter adapters and analysis routing; Grammar-Kit convention remains attached here. |
| `editor-lsp` | LSP4J model, transport/client and session orchestration. |
| `editor-core` | Embeddable Compose integration and editor host. The migrated host is still transitional while native Compose input/rendering replaces the Sora AndroidView bridge. |
| `sora-editor` | Isolated upstream Sora source and compatibility boundary; not the final rendering engine and not part of `editor-api`. |

## Standalone Editor Core application

`:editor-core:editor-app` is the independent Android application host for compiling and exercising
the editor-core implementation on a device. It is intentionally separate from `:core:app` and
directly depends on the active editor modules so module API and packaging regressions are caught by
its own `assembleDebug` task.

The application currently provides:
- A Compose-hosted interactive editor page for the existing Sora compatibility adapter, including
  text input, selection, undo/redo and widget configuration.
- A Piece Tree stress page that incrementally builds a large document, reads a bounded window and
  reports storage statistics without flattening the document into one String.

The Sora AndroidView bridge remains transitional and does not yet propagate Piece Tree edit
transactions bidirectionally. Therefore the app does not route large documents through Sora or
claim that native Compose rendering, language services, LSP and all editing features are already
unified into one end-to-end host. Those integrations remain separate acceptance targets.

Build locally with:

```bash
./gradlew :editor-core:editor-app:assembleDebug
```

## Floating editor selection actions

The active `:editor-core:editor-core` module exposes `EditorFloatingSelectionToolbar` and `EditorSelectionAnchorState`. `:editor-core:editor-presentation` provides `EditorSelectionAnchorGeometryMapper`, which derives root-local bounds from the exact versioned `EditorLayoutSnapshot` and grapheme-safe caret geometry. The native renderer must publish these bounds on selection, scroll and layout changes with a monotonic geometry revision; byte offsets alone are not sufficient to position the toolbar. See [the complete Floating Selection Toolbar contract](../core/actions/FLOATING_SELECTION_TOOLBAR.md). The live geometry producer must be mounted by the active native Compose editor renderer; the deprecated root `editor/impl` tree is not an integration target.

## Architecture constraints

- One authoritative Piece Tree; do not add a second Rope/Buffer.
- The logical document remains one document across pages; paging owns bounded windows, not text truth.
- Large-file I/O must not materialize the entire document as a `String`, `CharArray` or `ByteArray`.
- Asynchronous search, diff, language, layout and LSP results must be revision-fenced and use version-bound snapshots/leases.
- LSP and JSON-RPC are implemented with Eclipse LSP4J; do not add custom framing or DTO stacks.
- Tree-sitter/ATS syntax facts are not a substitute for a type system or full project index.
- Keep original package names and public FQCNs during module consolidation. Do not mix this work with broad package renames.
- All Android SDK/NDK versions come from the root build conventions and BuildConfig.
- Keep Sora independent. The final editor host must be native Jetpack Compose and must not depend on Sora CodeEditor through AndroidView.

## Build and validation

The module mapping and acceptance gates are maintained in [the consolidation plan](../docs/Development-Plan/editor/EDITOR_CORE_MODULE_CONSOLIDATION_PLAN.md). Current source inventory and validation state are in [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

A source move or successful Gradle configuration is not proof of runtime completeness. The consolidation PR must pass the targeted Editor Core workflow; the 100 MiB byte-integrity, memory/performance and device acceptance suite remains a separate gate.


## Contextual editor Actions and debug inspector

- `EditorFloatingSelectionToolbar` binds the renderer-published, context-fenced selection anchor to the canonical selection Action tree and now renders `ActionFloatingToolbar` with deterministic semantic recommendations plus optional host/AI recommenders.
- The toolbar uses the dedicated `ActionSource.SELECTION_TOOLBAR` dispatch source and continues to invoke through `ComposeActionHostScope` / `ActionDispatcher`.
- Pass `debugOverlay = { ready -> EditorActionInspectorOverlay(runtime, ready) }` from a debug-only editor host to mount the live Context/Tree/Task/Event inspector. This automatically enables resolver diagnostics for that host.
- `EditorActionInspectorOverlay` is under `editor-core/editor-core/src/debug/kotlin`; it is excluded from release builds. The editor renderer must still publish real geometry through `EditorSelectionAnchorState` using `EditorSelectionAnchorGeometryMapper`.
- Full contracts and source map: `core/actions/CONTEXTUAL_ACTIONS_INSPECTOR_AND_FLOATING_TOOLBAR.md`.
