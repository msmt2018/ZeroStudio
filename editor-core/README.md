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

The consolidation is being applied in phases. Phase 1 groups are now represented by the following physical Gradle modules:

| Active module | Responsibility |
| --- | --- |
| `editor-api` | Stable public editor contracts; no Compose, Android View or Sora types. |
| `document-model` | Logical document identity, revisions, transactions and snapshot leases (pending Phase 2 merge into `document-engine`). |
| `document-storage` | Authoritative Piece Tree storage (pending Phase 2 merge into `document-engine`). |
| `piecetable` | Piece Table/Piece Tree primitives (pending Phase 2 merge into `document-engine`). |
| `document-paging` | Global page index and bounded window cache (pending Phase 3 merge with `paged-document-engine`). |
| `paged-document-engine` | Versioned page-session state machine (pending Phase 3 merge into `document-paging`). |
| `document-io` | Streaming load/save and byte-preserving metadata (pending Phase 3 merge with recovery). |
| `document-recovery` | Recovery checkpoints and edit journal (pending Phase 3 merge into `document-io`). |
| `editor-runtime` | Session model, typed events, commands and input pipeline. |
| `editor-presentation` | Layout, viewport, rendering and decorations. |
| `editor-tools` | Incremental search and diff. |
| `editor-language` | Language contracts and Grammar-Kit generation (pending Phase 4 adapter consolidation). |
| `editor-language-ats` | ATS/TSH adapter (pending Phase 4 merge into `editor-language`). |
| `editor-treesitter` | Tree-sitter runtime adapter (pending Phase 4 merge into `editor-language`). |
| `editor-analysis` | Version-aware symbol resolver (pending Phase 4 merge into `editor-language`). |
| `editor-lsp` | LSP4J models, transport, document sync and session orchestration. |
| `editor-core` | Final embeddable Compose integration (renamed from `editor-compose` in Phase 4). |
| `sora-editor` | Separate upstream Sora source/compatibility boundary. |

The Phase 1 consolidation removed 12 old project paths and introduced three new target projects, reducing the active inventory from 27 to 18. The remaining 7-module reduction is scheduled for Phases 2–4. This table records Gradle ownership, not feature-completion status.

## LSP4J is mandatory

All Language Server Protocol work—public API types, initialization, capabilities, requests, notifications, JSON-RPC, serialization, transport launchers and lifecycle—must use Eclipse LSP4J. The version catalog currently pins `lsp4jVersion = 1.0.0`.

- `editor-api` exposes official `org.eclipse.lsp4j` protocol types in its public LSP contracts.
- `editor-lsp` owns versioned position/edit/document-sync adapters and uses official LSP4J data classes.
- `editor-lsp` uses `LSPLauncher` / `Launcher` and LSP4J JSON-RPC; stdio stdout is reserved for protocol frames and stderr is drained separately.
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
- `editor-lsp`: position/edit/document-sync adapters, capability negotiation, JSONC server definitions and persistent per-server registry.
- `editor-lsp`: official LSP4J launcher, LanguageClient forwarding, stdio process transport, process/socket/auto resolution and Termux RUN_COMMAND bridge.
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

Consolidation base: `cf35246e85d074b8977a4313b78b1e3ef36cb41f`; Phase 1 working branch: `feat/editor-core-consolidation-phase1`.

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
