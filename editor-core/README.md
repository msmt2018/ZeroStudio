# Editor Core

This directory is the repository-root workspace for managing ZeroStudio's editor core component modules.

It is separate from the existing `editor/` directory. The existing editor architecture documents and implementation directories remain in place; this directory establishes the dedicated location for independently managed core modules and their future Gradle builds.

## Scope

Editor core owns the reusable editing and document-processing capabilities:

- Document storage, editing transactions, snapshots and undo/redo.
- Large-file paging, page indexing and bounded window/cache management.
- Text encoding, streaming file I/O and lossless save behavior.
- Cursor, selection, input commands, viewport, layout and rendering.
- Search, line/offset mapping, folding and editor navigation primitives.
- Syntax parsing/highlighting integration and language-service boundaries.

IDE shell concerns such as project navigation, file tree, tabs, tool windows and application-level settings remain outside this directory.

## Intended module organization

The following is a logical ownership map, not a declaration that these Gradle modules already exist.

| Module | Responsibility |
| --- | --- |
| `document-model` | Canonical document API, 64-bit offsets, versions, snapshots and edit transactions |
| `document-storage` | Piece Tree/Piece Table, original/add stores, piece coalescing and storage compaction |
| `document-paging` | Global page index, windowed buffers, prefetch, pinning and eviction |
| `document-io` | Streaming load/save, encoding and BOM metadata, line-ending preservation and storage-provider adapters |
| `editor-input` | Input commands, cursor, selection, composition and key handling |
| `editor-viewport` | Visible-line calculation, scrolling, folding and viewport state |
| `editor-layout` | Text measurement, wrapping, visual-row mapping and incremental layout |
| `editor-rendering` | Text/token rendering and drawing primitives |
| `editor-search` | Incremental whole-document search and indexing |
| `editor-language` | Parser/highlighter integration and language-feature contracts |

Module names and boundaries may be adjusted after dependency and source ownership audits. Avoid splitting tightly coupled internals into unnecessary micro-modules.

## Architectural constraints

1. Maintain one continuous logical document; paging is a bounded-memory cache/window strategy, not a semantic document split.
2. Use 64-bit global byte offsets and explicit conversions to code-point, UTF-16, line/column and visual coordinates.
3. Do not materialize a full-file `String`, `CharArray` or `ByteArray` for large documents.
4. Keep storage and document semantics independent of Android UI classes.
5. Run file I/O, search, parsing and expensive layout work incrementally off the UI thread.
6. Preserve source encoding, BOM, line-ending distribution and final-newline state during save.
7. Keep edits transactional and versioned; reject or rebase stale asynchronous results.
8. Keep Android SDK/NDK and shared dependency versions aligned with the repository's central build conventions.
9. Retain upstream license notices and record provenance for reused implementations.

## Large-file baseline

The initial product target is stable direct editing of complete files up to 100 MiB, including files with millions of lines or exceptionally long lines. The resident memory budget must be bounded independently of file size and measured across Java heap, native heap and process RSS.

## Relationship to existing documentation

See [Editor Architecture](../editor/README.md), [Core Comparison](../editor/CORE_COMPARISON.md), [Paged Document Engine](../editor/PAGED_DOCUMENT_ENGINE.md) and [Implementation Plan](../editor/IMPLEMENTATION_PLAN.md) for the current architecture baseline and validation plan.

## Gradle integration

Do not add placeholder Gradle projects to `settings.gradle.kts` before their source ownership, public API, dependency direction and test strategy are defined. Each module should be introduced with a real build, tests and documented API boundary.
