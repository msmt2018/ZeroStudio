# Editor Core

This directory contains the Android Library modules for ZeroStudio's editor engine and document subsystem. The existing `editor/` implementation and architecture documents remain in place while source ownership is migrated incrementally.

## Module inventory

| Module | Responsibility |
| --- | --- |
| `editor-ui` | Shared editor UI facade and host-facing orchestration contracts; renamed from the former `core` scaffold. |
| `editor-view` | Concrete Android View widget and platform input/rendering adapter. |
| `document-recovery` | Crash-safe recovery checkpoints, incremental edit journals and restoration. |
| `editor-decoration` | Versioned range-based visual decorations for diagnostics, search, diffs and annotations. |
| `editor-command` | Typed editor commands, registration, capability checks and execution orchestration. |
| `document-model` | Canonical document identity, 64-bit offsets, versions, snapshots, edit transactions, dirty state and undo/redo contracts. |
| `document-storage` | Piece Tree/Piece Table backing stores, piece indexing, coalescing and compaction. The relocated piecetable implementation is the migration source; do not fork it. |
| `document-paging` | Global page index and bounded window cache: page loading, pinning, prefetch, accounting and eviction. Pages are cache windows, never separate documents. |
| `document-io` | Streaming load/save, encoding, BOM metadata, line-ending preservation, final-newline state and storage-provider adapters. |
| `editor-event` | Typed editor-domain event contracts for document changes, cursor/selection, viewport and language updates. |
| `editor-model` | Editor session/state/configuration, selection and caret models, command metadata and presentation-independent editor state. |
| `editor-input` | Keyboard/IME pipeline, cursor movement, selection operations, composition handling and edit-command dispatch. |
| `editor-viewport` | Viewport state, visible ranges, scrolling, folding and viewport-to-document coordination. |
| `editor-layout` | Text measurement, line breaking, wrapping, visual-row mapping and incremental layout. |
| `editor-rendering` | Visible text/token rendering primitives and draw scheduling; consumes bounded viewport/layout output. |
| `editor-view` | Android View host and editor widget/controller integration. Connects input, viewport, layout and rendering without owning document storage or language engines. |
| `editor-search` | Incremental whole-document search, result ranges and optional index maintenance across page boundaries. |
| `editor-diff` | Document/version comparison, change ranges, diff computation and coordinate mapping. |
| `editor-language` | Language identity, capabilities, grammar selection and editor-facing language-feature contracts. |
| `editor-language-ats` | Windbell TSH integration: ATS selectors, embedded Tree-sitter Queries, optional Regex execution, normalized captures and semantic-style adaptation. |
| `editor-treesitter` | Tree-sitter runtime integration, parser lifecycle, incremental syntax trees, query execution and grammar loading. |
| `editor-analysis` | Background diagnostics, symbols, references, semantic results and version-aware analysis orchestration. |
| `editor-lsp-model` | LSP protocol data models and constants, independent of transport and editor UI. |
| `editor-lsp-client` | JSON-RPC transport/client, framing, request correlation, cancellation, lifecycle and connection abstractions. |
| `editor-lsp` | Editor LSP integration: document synchronization, server capabilities and language-feature adapters. |
| `piecetable` (migration source) | Existing Piece Tree/Piece Table implementation retained during migration into `document-storage`. |

All modules are registered as Android Library projects. Names use lowercase kebab-case; requested `editor-Event` and `editor-lsp-Client` normalize to `editor-event` and `editor-lsp-client`.

## Architectural boundaries

- `document-model` owns the single logical document and its versioned editing semantics.
- `document-storage` owns canonical backing storage. `piecetable` remains the migration source; do not implement a second Piece Tree.
- `document-paging` is a bounded-memory cache/window strategy. Page boundaries never split document identity or editing semantics.
- `document-io` preserves original bytes and metadata where supported; saving must not silently normalize encoding or line endings.
- `editor-model`, `editor-input`, `editor-viewport`, `editor-layout` and `editor-rendering` separate editor state, input, viewport, geometry and drawing.
- `editor-language` defines language contracts; `editor-treesitter` owns parser/runtime integration; `editor-language-ats` adapts Windbell TSH highlighting; `editor-analysis` owns analysis orchestration; LSP modules own protocol models, transport and editor integration.
- `editor-event` defines domain events and must not depend on Activity/Compose UI types.
- `editor-ui` coordinates host-facing editor UI integration; `editor-view` owns the concrete Android View widget.
- `document-recovery` persists recoverable edits independently of interactive undo/redo history.
- `editor-decoration` stores versioned document-range overlays; it does not own text or mutate documents.
- `editor-command` dispatches typed operations through document transactions and does not mutate backing storage directly.

## Dependency policy

Each project has an independent Android Library build script and is registered in Gradle. Inter-module dependencies are intentionally not wired yet: source ownership and stable public contracts must be audited before creating dependency edges. This prevents premature cycles and avoids exposing implementation details as public APIs. Keep dependency direction from low-level document/core contracts toward higher-level editor integrations.

## Large-file invariants

1. Maintain one continuous logical document; paging is not semantic document splitting.
2. Use 64-bit global byte offsets and explicit conversions to code-point, UTF-16, line/column and visual coordinates.
3. Never materialize a full-file `String`, `CharArray` or `ByteArray` for large documents.
4. Run I/O, search, parsing and expensive layout work incrementally off the UI thread.
5. Preserve encoding, BOM, line-ending distribution and final-newline state.
6. Version asynchronous results and reject or safely rebase stale results.
7. Bound decoded-page, layout and syntax caches; measure Java heap, native heap and process RSS independently.

## Related architecture documents

- [Editor Architecture](../editor/README.md)
- [Core Comparison](../editor/CORE_COMPARISON.md)
- [Paged Document Engine](../editor/PAGED_DOCUMENT_ENGINE.md)
- [Implementation Plan](../editor/IMPLEMENTATION_PLAN.md)

The initial product target remains stable direct editing of complete files up to 100 MiB, including millions of lines and exceptionally long lines. These scaffolds do not imply that runtime functionality or source migration is complete.
