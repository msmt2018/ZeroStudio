> **DEPRECATED / 已废弃：历史资料，不适用于新编辑器。**  
> 本目录 `editor/` 下的旧模块源码、架构说明、模块划分、迁移方案和示例代码均不再作为 ZeroStudio 新编辑器的实现依据。禁止将本目录中任何模块源码迁移、复制、改名或包装到新编辑器。新架构从零开发，要求见 [新编辑器架构与开发要求](../docs/Development-Plan/editor/NEW_EDITOR_ARCHITECTURE.md) 和 [Compose BaseActivity 开发规范](../docs/Development-Plan/core/COMPOSE_BASE_ACTIVITY_SPEC.md)。以下正文仅保留作历史记录，不能覆盖上述新规范。

---

# Editor Core Comparison and Selection

## 1. Context

The two discussions considered Sora Editor, Kortex, Monaco, CodeMirror and the Android implementation in X Editor. They are different kinds of candidates: native Android editor libraries, browser editor frameworks and a complete Android app with separable editor modules. Compare capabilities and integration cost rather than treating them as drop-in equivalents.

## 2. Candidate comparison

| Candidate | Architecture | Advantages | Risks / validation needs |
| --- | --- | --- | --- |
| [Sora Editor](https://github.com/Rosemoe/sora-editor) | Android-native editor View | Native input/rendering integration and established Android editing interactions | Verify document model, whole-file copies, long-line behavior, indexing, undo and bounded-cache behavior against 100 MiB target |
| Kortex | Editor-core candidate from the comparison | Evaluate its document model, renderer, APIs and Android embedding | Verify exact upstream project/version, license, maintenance, public API and reproducible large-file tests before adoption; do not infer capabilities from name alone |
| [Monaco](https://github.com/microsoft/monaco-editor) | Browser/TypeScript editor | Mature editor features, model/editor separation, language tooling and Piece Tree lineage | WebView/browser runtime adds IME, selection, accessibility, bridge, memory and lifecycle integration costs; not a native Android View |
| [CodeMirror](https://codemirror.net/) | Modular browser/TypeScript editor | Modular extension/state/transaction architecture and parser integrations | Same WebView boundary; native Android input, gestures, accessibility and large-document behavior need validation |
| [X Editor](https://github.com/msmt2018/xedit-app) | Android application with dedicated editor and Piece Tree modules | Concrete Android reference combining Piece Tree, Tree-sitter background work, folding, search/replace and LSP | Application-level project is not automatically a reusable library; audit APIs, dependencies, module coupling and license before adapting |

## 3. X Editor as a concrete reference

Its README describes smooth scrolling, folding and editing of an 8.8 MB / 239,000-line C file. It documents a dedicated editor View module, a Piece Tree module ported from VS Code, Tree-sitter bindings, LSP, document I/O, search/replace, undo/redo and background parsing.

This demonstrates a useful Android architecture pattern: separate editor rendering, text storage and language services. It does not prove 100 MiB support. ZeroStudio must independently test 32 MiB and 100 MiB fixtures, especially long lines, page-boundary edits and memory pressure.

## 4. Recommended direction

Keep a native Android editor surface for ZeroStudio and adopt the architecture:

**Chunked Piece Tree + Page Index + Windowed Buffer Cache + Versioned Snapshot + Streaming I/O.**

Audit existing ZeroStudio editor modules first and reuse sound public contracts. Do not transplant the complete X Editor application or introduce a second competing document model without an explicit compatibility and license review.

Monaco and CodeMirror remain useful references for transactions, extension APIs and language tooling. A WebView-based editor mode may be considered separately, but it should not be the default solely because the web editor has a mature feature set.

## 5. Required adoption checklist

- License compatibility, attribution and source provenance.
- Public API stability and ability to embed without app-level screens.
- Text model and all hidden whole-file materialization paths.
- Byte, code-point, UTF-16 and line/column offset semantics.
- Long-line and line-index complexity.
- Undo/redo representation and memory budget.
- Background parsing, cancellation, versioning and stale-result rejection.
- Rendering virtualization, wrapping and folding cost.
- Search across page boundaries and regex streaming limitations.
- SAF/path I/O and BOM/EOL/encoding preservation.
- JNI/native crash surface, ABI support, test coverage and Android API compatibility.
- Dependency footprint, maintenance and migration cost.

## 6. Benchmark protocol

Use the same devices and fixtures for each candidate: 1 MiB, 8.8 MiB, 32 MiB and 100 MiB; millions of short lines; a very long line; minified JSON; Unicode-heavy source; CRLF; and mixed line endings.

Measure cold open, time-to-interactive, jump to start/middle/end, fling/scroll frame pacing, edit latency, page-boundary edits, search/replace throughput, wrap/fold cost, undo/redo, save/reopen byte equality, peak RSS, Java/native heap, allocation rate, GC pauses, ANRs and crashes. Record device, OS, cache state and fixture shape with every result.
