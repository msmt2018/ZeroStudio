> **DEPRECATED / 已废弃：历史资料，不适用于新编辑器。**  
> 本目录 `editor/` 下的旧模块源码、架构说明、模块划分、迁移方案和示例代码均不再作为 ZeroStudio 新编辑器的实现依据。禁止将本目录中任何模块源码迁移、复制、改名或包装到新编辑器。新架构从零开发，要求见 [新编辑器架构与开发要求](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md) 和 [Compose BaseActivity 开发规范](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md)。以下正文仅保留作历史记录，不能覆盖上述新规范。

---

# ZeroStudio Editor Architecture

Status: architecture proposal and migration baseline. Target repository: msmt2018/ZeroStudio. Related reference: msmt2018/xedit-app.

## 1. Goals and scope

ZeroStudio needs a native Android code editor that can open and directly edit a complete 100 MiB file, including millions of lines and exceptionally long lines. Paging is a bounded-memory cache/window strategy, not a semantic split into independent documents. All editing, selection, search, undo/redo, parsing and saving retain one continuous logical-document model.

The architecture is designed to avoid whole-file String/CharArray/ByteArray copies, UI-thread parsing and unbounded per-line/per-character allocations. This document is a design baseline; it does not claim all components are already implemented.

## 2. Core decisions

1. Use a Chunked Piece Tree / Piece Table with immutable original storage and append-only added storage.
2. Add a global Page Index and bounded Windowed Buffer Cache. Logical pages retain 64-bit global offsets.
3. Keep one document identity and version across all pages. Page boundaries must not affect editing semantics.
4. Use 64-bit global byte offsets internally; convert explicitly to Unicode scalar, UTF-16, line/column and visual coordinates.
5. Use copy-on-write snapshots and transaction-based undo/redo.
6. Load, search, parse and save incrementally on background workers.
7. Preserve BOM, encoding, line-ending distribution and final-newline state. Do not silently normalize source bytes.
8. Keep the editor core cohesive. Text storage, editing transactions and undo are not separate modules merely for the sake of splitting them.
9. Activity/Fragment/Compose host owns IDE screen UI; editor core owns text editing and viewport behavior.

## 3. System architecture

~~~text
Android Activity / Fragment / Compose host
                 |
          EditorView / Controller
                 |
      Viewport + Input + Selection + Layout
                 |
          Editor Document Facade
                 |
       Paged Document Engine / Snapshot
          |           |            |
      Piece Tree   Page Index   Window Cache
          |           |            |
 Original Store   Line/offset   Page loader
 Add Store        summaries     Eviction policy

Background services:
 Tree-sitter / TSH syntax pipeline
 LSP client / JSON-RPC
 Search and indexing workers
 Diagnostics, completion, formatting, diff
 Streaming file I/O
~~~

The document facade is the sole semantic access point. Consumers must not read backing stores or mutable page buffers directly.

## 4. Module boundaries

Preserve and evolve the existing editor directories: api, ide-language, impl, lexers, lsp and piecetable. Avoid a parallel document model or redundant micro-modules.

| Area | Responsibility |
| --- | --- |
| editor/api | Stable public contracts, editor configuration, events, document handles and extension points |
| editor/impl | Integrated editor View/controller, input, selection, layout, rendering, viewport and document facade |
| editor/piecetable | Piece Tree stores, edit operations, summaries, snapshots and transactions; no Android View dependency |
| editor/ide-language | Legacy language identity, language feature routing and editor-facing contracts during migration |
| editor-core/editor-language | New language identity and capability contracts |
| editor-core/editor-treesitter | Tree-sitter runtime, grammar loading and incremental syntax trees |
| editor-core/editor-language-ats | Windbell TSH adapter: ATS / embedded Query highlighting, optional Regex, capture normalization and semantic style mapping |
| editor/lexers | Lexer/highlighter adapters and token presentation contracts |
| editor/lsp | JSON-RPC/LSP transport, protocol models and document synchronization |
| document I/O boundary | Streaming load/save, SAF/path adapters and encoding metadata; keep separate from in-memory structures |

Ownership:
- Editor core: cursor/selection, input commands, layout, visible-line rendering, folding/bracket presentation, scrolling and editor actions.
- Document engine: canonical content, edits, snapshots, offset/line mapping, undo/redo and dirty state.
- Language layer: parsing and language contracts; ATS/TSH highlighting; diagnostics, completion, symbols, navigation and formatting adapters. Keep ATS execution separate from Tree-sitter parser ownership and from final rendering.
- IDE host: tabs, file tree, project lifecycle, tool windows, menus and settings screens.

## 5. Coordinates and consistency

Canonical storage coordinate is a 64-bit global byte offset. Maintain explicit conversions to UTF-8/code-point boundaries, UTF-16 offsets for Android/LSP, logical line/column and visual rows. Visual rows differ from logical lines because wrapping and folding affect display only.

Every edit is an atomic transaction with base/result version, replacement ranges and undo metadata. Background results carry the source document version; stale highlighting, diagnostics, search results and layout are discarded or safely rebased.

## 6. Large-file product targets

| Property | Target |
| --- | --- |
| Default complete-file size | 100 MiB |
| Initial logical page size | 1–4 MiB, tuned by measurement |
| Global offsets | 64-bit |
| Resident working set | Viewport pages + bounded nearby prefetch + pinned reader pages |
| Search/edit/undo/save | Whole-document semantics across page boundaries |
| UI thread | No whole-file decode, parse, search or save |
| Save | Streaming, cancellable, atomic replacement where provider supports it |

A 100 MiB source file is not a 100 MiB RAM budget. Track Java heap, native heap and peak RSS independently.

## 7. Correctness and performance rules

- Never build a hidden full-file compatibility String.
- Never assume a page boundary is a line, UTF-8 or CRLF boundary.
- Do not create one object per character or token in hot paths.
- Coalesce adjacent pieces and compact append storage safely.
- Bound decoded-page, layout and syntax caches.
- Keep parser/search/save readers on stable snapshots.
- Preserve long-line correctness without allocating one giant layout array.
- Instrument page faults, cache hit ratio, allocation rate, GC, parser lag and snapshot retention.

## 8. Validation matrix

Test empty/single-line files, millions of short lines, multi-megabyte lines, UTF-8 BOM, supported non-UTF-8 encodings, invalid byte sequences, LF/CRLF/CR, missing final newline, page-boundary edits, cross-page search, undo/redo, concurrent snapshots, save cancellation, SAF failures, rapid scroll and 100 MiB stress.

## 9. Related documents

- [Core comparison](CORE_COMPARISON.md)
- [Paged document engine](PAGED_DOCUMENT_ENGINE.md)
- [Implementation plan and validation](IMPLEMENTATION_PLAN.md)

## 10. Reference material

- [X Editor Android implementation](https://github.com/msmt2018/xedit-app)
- [VS Code](https://github.com/microsoft/vscode) Piece Tree design lineage
- [Tree-sitter](https://tree-sitter.github.io/tree-sitter/)
- [Language Server Protocol](https://microsoft.github.io/language-server-protocol/)
- [Android Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)

Retain upstream licenses and notices for any reused code.
