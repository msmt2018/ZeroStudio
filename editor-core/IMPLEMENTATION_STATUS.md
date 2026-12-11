# editor-core implementation inventory and progress

> Audit snapshot: `main` at the pre-cleanup source inventory. This is a repository-tree/source-presence audit; it is not a successful build or runtime acceptance report. A module is not considered implemented merely because its README, Gradle file, or manifest exists.

## Source implementation status

### Implemented source-bearing modules

| Module | Source evidence | Assessment |
|---|---|---|
| `editor-api` | `engine/EditorEngine.kt`, `session/EditorSession.kt`, `document/EditorDocument.kt`, `command/EditorCommand.kt`, `model/EditorCursor.kt`, language, encoding, extension, input, layout and LSP contracts | The canonical public API is `com.zerostudio.idea.editor.api`. The obsolete parallel `com.zerostudio.idea.editorcore.api` source set has been removed. The API contains concrete models, validation/routing helpers and tests, but does not by itself provide the complete editor runtime. |
| `piecetable` | Piece Tree implementation, buffer builder/snapshot, text slice, RB tree, position/range/string/char utilities; extensive shared tests and Android device test | Existing concrete storage implementation and test suite. Integration with the new document-model/paging/IO architecture and 100 MiB product acceptance is not established by this tree audit. |

### Scaffold-only modules

The following directories currently contain README, Gradle build configuration and/or AndroidManifest scaffolding, but no production Kotlin/Java implementation source in their `src/main` trees:

- `document-io`
- `document-model`
- `document-paging`
- `document-recovery`
- `document-storage`
- `editor-analysis`
- `editor-command`
- `editor-decoration`
- `editor-diff`
- `editor-event`
- `editor-input`
- `editor-language`
- `editor-language-ats`
- `editor-layout`
- `editor-lsp-client`
- `editor-lsp-model`
- `editor-lsp`
- `editor-model`
- `editor-rendering`
- `editor-search`
- `editor-treesitter`
- `editor-ui`
- `editor-viewport`
- `editor-view`

This inventory describes source presence, not whether build configuration or README text is useful. It does mean the target runtime capabilities in these modules are not implemented in the inspected source tree.

## Plan items not completed (from NEW_EDITOR_ARCHITECTURE.md)

1. **Module/path reconciliation:** the target integration module is `editor-core`, but the physical/project inventory still includes `editor-ui`; target removal of `editor-view` is not completed. Gradle include names, dependency edges and docs need reconciliation.
2. **Document model:** logical document identity/revision, 64-bit coordinate conversions, authoritative snapshots, dirty-state tracking, edit transaction implementation and undo/redo semantics are not implemented in `document-model`.
3. **Storage integration:** the `piecetable` module has source, but the new `document-storage` module has no implementation source; adapter integration and storage ownership contracts remain unfinished.
4. **Paging:** global page index, bounded window cache, pinning/eviction, prefetch, dirty-window safety, and long-line/page-boundary handling are not implemented in `document-paging`.
5. **Streaming IO:** incremental load/save, storage-provider abstraction, byte-preserving encoding/BOM/line-ending metadata and cancellation/failure handling are not implemented in `document-io`. The new API declares save contracts, but no service implementation exists.
6. **Recovery:** checkpoint creation, edit journal, crash recovery and recovery validation are not implemented in `document-recovery`.
7. **Session/orchestration:** concrete `EditorEngine`/`EditorSession` implementations and lifecycle orchestration are absent.
8. **Commands/events/input:** command registration/execution, typed domain event delivery, keyboard/IME/composition pipeline, selection and caret operation coordination are absent.
9. **Viewport/layout/rendering/UI:** visible-range model, scrolling/folding coordination, incremental line layout/visual-row mapping, Compose rendering primitives and embeddable Compose editor host are absent.
10. **Search/diff/decorations:** incremental whole-document cross-page search, diff coordinate mapping, and revision-aware diagnostics/search/diff decorations are absent.
11. **Language/Tree-sitter/analysis/LSP:** language registration, parser/grammar lifecycle, incremental parse-tree integration, version-aware diagnostics/analysis, LSP model/transport/client integration are absent from the new modules. ATS module currently has documentation/build scaffold but no production source.
12. **Core/common layout and BaseActivity:** the architecture requires reusable adaptive/responsive layout APIs and Compose BaseActivity capabilities in `core/common`; they are not evidenced as implemented by this `editor-core/` tree audit.
13. **Validation and acceptance:** new-module unit/instrumented tests, 100 MiB open/edit/save memory/performance benchmarks, byte-integrity tests, Unicode/invalid-byte tests, cross-page edit/search, long-line coverage, concurrent snapshot and cancellation/provider-failure tests are not evidenced. Build and runtime acceptance must be run before declaring completion.

## Required large-file acceptance gates

- One logical document across pages; 64-bit global byte offsets and explicit byte/UTF-16/code-point/line/visual coordinate mapping.
- No full-file `String`, `CharArray` or `ByteArray` materialization in the large-file path.
- Streaming load/save preserving encoding, BOM, LF/CRLF/CR distribution and final-newline state.
- Bounded page, syntax, layout and snapshot caches with explicit memory budgets.
- Stale asynchronous results rejected or safely rebased by revision.
- Full 100 MiB tests including multi-million-line and very-long-line files; byte-for-byte output integrity and Java Heap/Native Heap/RSS measurements.

## Immediate implementation sequence

1. Continue completing the canonical `editor-api` stable contracts (session configuration, lifecycle/error semantics, save and extension capability contracts) without binding it to Compose or implementation modules.
2. Implement concrete `document-model` against these contracts, with revisioned transactions/snapshots and undo-redo semantics.
3. Integrate the existing Piece Tree through `document-storage`; add property/regression tests.
4. Implement global paging/window cache and then streaming byte-preserving IO.
5. Add recovery journal/checkpoints, session orchestration, commands/events/input.
6. Implement viewport/layout/rendering/Compose host, then search/diff/language/ATS/analysis/LSP.
7. Reconcile module names and remove `editor-view`; execute Gradle and the 100 MiB acceptance suite.
