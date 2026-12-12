# Editor Core

> **Architecture status:** ZeroStudio's document/editor engine is a new implementation. The upstream Sora Editor source is maintained separately in [`sora-editor/`](sora-editor/). See [the new editor architecture specification](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md).

This directory contains the new Android Library modules for ZeroStudio's editor engine and Compose editor integration. The root-level `editor/` directory is deprecated historical material and is not a source of implementation code for this architecture.

## Non-negotiable rules

- Do not copy, migrate, rename, wrap or otherwise reuse source code from any module under the root-level `editor/` directory.
- Create `editor-api` from scratch. The legacy `:editor:api` is not its implementation source.
- Rename the current `editor-ui` integration module/path to `editor-core`; it is an integration layer, not a single-module dumping ground.
- Remove `editor-view` from the new architecture. The new editor surface and all editor UI are implemented with native Jetpack Compose.
- All UI, widgets, layouts, gestures, interaction states and animations in modules under this directory use Jetpack Compose and follow Material 3 guidance.
- Support both reusable adaptive layouts (window-aware structural changes) and responsive/flow layouts (content reflow within constraints). Shared contracts and Compose APIs belong in `core/common`, not only in editor screens.
- The app-wide Compose BaseActivity and its detailed requirements are specified in [Compose BaseActivity development specification](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md).

## Sora Editor source module

Editor-related dependency development must continue to use `composite-builds/build-deps/editor`. Keep editor dependency included-build projects, their build logic and related dependency configuration in that composite-build workspace. `editor-core/` in the main build owns the new editor feature modules and integration; it does not replace or absorb that dependency development workspace. Consume those projects through the repository's existing composite-build / dependency-substitution configuration. Inspect the actual Gradle settings before changing project paths or coordinates, and do not duplicate dependency source/build definitions in both locations.

The module keeps the upstream package namespace `io.github.rosemoe.sora` for compatibility. ZeroStudio modules consume it through `projects.editorCore.soraEditor`. The `composite-builds/build-deps` build remains reserved for dependencies that are intentionally maintained as included-build projects.

The root-level `editor/` directory remains deprecated historical material and is not the source of the Sora module migration.

## Target module responsibilities

| Module | Responsibility |
| --- | --- |
| `editor-api` | Stable public editor contracts; no Compose, Android View or Sora types. Public LSP contracts use official Eclipse LSP4J types. |
| `sora-editor` | Sora language/analyzer capability adapter; must not subclass or embed `CodeEditor` |
| `editor-core` | Integration/orchestration and final embeddable Compose editor UI |
| `document-model` | Single logical document, versions, 64-bit offsets, transactions and snapshots |
| `document-storage` | Authoritative Piece Tree/Piece Table storage |
| `document-paging` | Global page index and bounded window cache; pages are never separate documents |\n| `paged-document-engine` | Versioned page-session orchestration, state machine, request fencing and prefetch coordination; no text/cache ownership |
| `document-io` | Streaming load/save and byte-preserving metadata |
| `document-recovery` | Recovery checkpoints and edit journal |
| `editor-model` | Editor session and presentation-independent state |
| `editor-event` | Typed editor-domain events |
| `editor-command` | Typed commands and execution coordination |
| `editor-input` | Keyboard, IME, selection and edit input pipeline |
| `editor-viewport` | Visible ranges, scrolling and folding coordination |
| `editor-layout` | Text measurement, line breaking and visual-row mapping |
| `editor-rendering` | Compose-facing text/token/decorations rendering primitives |
| `editor-decoration` | Versioned diagnostic/search/diff decorations |
| `editor-search` | Incremental whole-document search across pages |
| `editor-diff` | Document comparison and coordinate mapping |
| `editor-language` | Language contracts and capabilities |
| `editor-treesitter` / adapters | Parser runtime, grammar loading and TSH/ATS integration |
| `editor-analysis` | Version-aware diagnostics and analysis |
| `editor-lsp-model`, `editor-lsp-client`, `editor-lsp` | LSP4J protocol models/adapters, LSP4J launcher transport and session orchestration |

This is a responsibility map, not an instruction to create duplicate modules. Verify the actual Gradle project inventory before changing module paths.

## LSP4J is mandatory

All Language Server Protocol work—public API types, initialization, capabilities, requests, notifications, JSON-RPC, serialization, transport launchers and lifecycle—must use Eclipse LSP4J. The version catalog currently pins `lsp4jVersion = 1.0.0`.

- `editor-api` exposes official `org.eclipse.lsp4j` protocol types in its public LSP contracts.
- `editor-lsp-model` owns versioned position/edit/document-sync adapters and uses official LSP4J data classes.
- `editor-lsp-client` uses `LSPLauncher` / `Launcher` and LSP4J JSON-RPC; stdio stdout is reserved for protocol frames and stderr is drained separately.
- `editor-lsp` owns session initialization, capability negotiation, shutdown and orchestration.
- Do not implement a parallel JSON-RPC parser, Content-Length framing, LSP DTO model or method registry.
- LSP positions use UTF-16 line/character coordinates; document storage remains 64-bit UTF-8 byte-offset based. Convert only through a version-bound mapper.
- Standard `didOpen` carries complete text. Oversized files must not be materialized just to satisfy LSP; use local Tree-sitter/TSH and explicit large-file degradation unless a separately validated server extension supports bounded streaming.

See [Editor API comprehensive plan](../docs/Development-Plan/editor/EDITOR_API_COMPREHENSIVE_PLAN.md) for the full capability map, lifecycle, mapping, safety, testing and milestones.\n\nSee [Editor Core source file map](../docs/Development-Plan/editor/EDITOR_SOURCE_FILE_MAP.md) for source navigation by module and responsibility.

## Sora / Compose boundary

The Sora dependency is consumed through `composite-builds/build-deps/editor`. The `editor-core/sora-editor` module is an adapter only. It must not subclass `CodeEditor`, embed it through `AndroidView`, or expose Sora types through `editor-api`. The final editor surface is native Jetpack Compose; Sora language primitives may be adapted only where they can operate against bounded, versioned document snapshots.

## Large-file invariants

1. Support direct editing of complete files up to the 100 MiB product target.
2. Keep one continuous logical document across all pages.
3. Use 64-bit global byte offsets and explicit coordinate conversions.
4. Never materialize a full-file `String`, `CharArray` or `ByteArray` for the large-file path.
5. Keep I/O, search, parsing and expensive layout work incremental and off the UI thread.
6. Preserve encoding, BOM, line-ending distribution and final-newline state.
7. Bound decoded-page, layout, syntax and snapshot caches.
8. Reject or safely rebase asynchronous results from stale document versions.

## Current implementation status

The presence of Gradle scaffolds or README entries does not mean the module is implemented. Before implementation, reconcile `settings.gradle.kts`, physical directories, Gradle project names, dependency edges and documentation with the target architecture. In particular, the current `editor-ui` and `editor-view` project entries must not be treated as satisfying the target names/constraints until the rename/removal is actually completed.

Current production sources in this branch include:
- `document-storage/PieceTreeDocumentBuffer`: streaming Piece Tree loading, immutable snapshots, bounded windows, slice-backed undo/redo, bounded search, streaming save and threshold-driven compaction.
- `document-paging/PieceTreePageCache`: existing version-aware UTF-16 LRU cache; scheduled for consolidation into the single Long-byte fragment cache path.\n- `paged-document-engine`: production lifecycle state model and generation-fenced page-window state machine; request orchestration remains planned.
- `editor-api`: document lifecycle, input/layout, feature and atomic WorkspaceEdit contracts; official LSP4J public types.
- `editor-lsp-model`: position/edit/document-sync adapters, capability negotiation, JSONC server definitions and persistent per-server registry.
- `editor-lsp-client`: official LSP4J launcher, LanguageClient forwarding, stdio process transport, process/socket/auto resolution and Termux RUN_COMMAND bridge.
- `editor-lsp`: LSP lifecycle, session registry, document sync and registered-server session manager.

These are real implementations, not demos. Remaining work includes the public byte-offset ↔ Piece Tree UTF-16 document adapter, complete LSP feature facade, WorkspaceEdit transaction executor, host Toolchain process-launch integration and 100 MiB device validation. Build/test status must be read from the latest CI run; source presence alone is not a pass.

## Full Editor Core plan and source map

The repository-wide audit and module-by-module production plan are maintained in:

- [Comprehensive Editor Core development plan](../docs/Development-Plan/editor/EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md)
- [Comprehensive Editor Core source file map](../docs/Development-Plan/editor/EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md)

These documents distinguish existing production sources from planned files, migrations, refactors and retired modules. A Gradle module directory or README is not evidence that its runtime feature is implemented.

## Related specifications

- [New editor architecture](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md)
- [Compose Editor API and Sora adapter](../docs/Development-Plan/editor/COMPOSE_EDITOR_API_AND_SORA_ADAPTER.md)
- [Editor API comprehensive plan](../docs/Development-Plan/editor/EDITOR_API_COMPREHENSIVE_PLAN.md)
- [Compose BaseActivity specification](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md)


## Current main implementation status — 2026-12-12

Audited main HEAD: `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`.

The module table above defines target ownership and dependency boundaries; it is not a statement that every target runtime exists. Current source inventory and implementation state:

- `:editor-core:document-model` contains the coordinate bridge, revision/dirty tracker, snapshot lease registry and transaction coordinator, with focused test sources. It has not yet replaced `PieceTreeEditorDocument` as the public document owner.
- `:editor-core:editor-event` contains the typed editor-domain adapter over `:flow-event:flow-event-core`; document/session event producers are not wired yet.
- `:editor-core:document-storage` still owns the Piece Tree and current `PieceTreeEditorDocument`; `:document-paging` owns a page cache, but fragment cache/lease ownership has not yet been consolidated there.
- `:editor-core:paged-document-engine` currently has the state model and generation-fenced state machine; full request/window orchestration remains planned.
- `:editor-core:editor-compose` currently contains `SoraCodeEditor`, which hosts the Sora CodeEditor through AndroidView. This is a transitional integration, not the final native Compose renderer specified above.
- `:editor-core:sora-editor` is the language/input adapter boundary; it does not make the AndroidView host a native Compose editor.

### Validation on the audited HEAD

- Actions Core Validation #383 failed compiling Compose renderer/instrumentation test sources due to unresolved `assertDoesNotExist`.
- Build Android APK #3313 failed at `:editor-core:sora-editor:compileDebugKotlin` due to unresolved Sora collection/IntSet types and resource `R` references. Native PuppyGit libraries had built successfully; instrumentation and APK upload were skipped.
- No 100 MiB device/performance acceptance report is available. Do not mark the editor as build-verified or production-ready.

See [comprehensive development plan](../docs/Development-Plan/editor/EDITOR_CORE_COMPREHENSIVE_DEVELOPMENT_PLAN.md), [comprehensive source map](../docs/Development-Plan/editor/EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md) and [implementation inventory](IMPLEMENTATION_STATUS.md) for the prioritized migration sequence.
