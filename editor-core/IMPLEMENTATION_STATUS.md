> **AUTHORITATIVE MAIN UPDATE — 2026-12-12**  
> 当前 main HEAD 审计与 11 模块物理源码清单见 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](../docs/Development-Plan/editor/MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md)。当前 main 已完成 27→11 的源码/Gradle 模块收敛；本文下方早期 27/18 模块统计、迁移分支名称和旧 HEAD 均为历史记录，不得当作当前布局。当前 11 模块的生产/测试文件数及真实路径以审计文档为准。当前 main HEAD `5f7c27b1` 的 Flow Event Core #322 与 Editor Core/Flow Event #846 均已在 `:flow-event:flow-event-core:compileKotlin` 失败，APK Build #3352 正在运行；不得标记 BUILD/UNIT_TEST/DEVICE/PERF 已通过。

## Module consolidation update — 2026-12-12

The 27 registered Editor Core projects have been physically consolidated into the 11 target projects defined in `EDITOR_CORE_MODULE_CONSOLIDATION_PLAN.md`. The migration branch is `refactor/editor-core-module-consolidation`; the latest source-tree cleanup commit is `3140133e134b26d3dd5f79e743c98abd113286fa`.

| Target module | Migrated source modules |
|---|---|
| `document-engine` | document-model, document-storage, piecetable |
| `document-paging` | paged-document-engine |
| `document-io` | document-recovery |
| `editor-runtime` | editor-model, editor-event, editor-command, editor-input |
| `editor-presentation` | editor-layout, editor-viewport, editor-rendering, editor-decoration |
| `editor-tools` | editor-search, editor-diff |
| `editor-language` | editor-language-ats, editor-treesitter, editor-analysis |
| `editor-lsp` | editor-lsp-model, editor-lsp-client |
| `editor-core` | editor-compose |
| `editor-api`, `sora-editor` | retained independently |

**Validation status: UNVERIFIED.** The migration branch updates the settings include list and targeted workflow task paths, but no successful exact-head Gradle/CI run is recorded here. Document owner/fragment lease ownership, native Compose replacement of the Sora AndroidView host, 100 MiB byte-integrity and device performance acceptance remain open. Do not infer runtime completion from the source moves.

---

# editor-core implementation inventory and progress

> Historical module consolidation update (2026-12-12): Phase 1 source aggregation was committed on `feat/editor-core-consolidation-phase1` at `c00806065273f1a9053c48aaba13ecf006e89312`, reducing the then-current inventory from 27 to 18 projects. **Current `settings.gradle.kts` inventory (2026-12-20): 12 `:editor-core:*` Gradle projects** — `document-engine`, `document-io`, `document-paging`, `editor-api`, `editor-core`, `editor-language`, `editor-lsp`, `editor-lsp-android`, `editor-presentation`, `editor-runtime`, `editor-tools`, and `sora-editor`. `editor-lsp-android` is the new platform adapter module; `editor-lsp` retains the platform-neutral `TermuxCommandLauncher` contract and transport orchestration. The historical 27 → 18 figures are not current counts. This source/layout migration does not establish compile, unit-test, packaging or runtime acceptance. See `docs/Development-Plan/editor/EDITOR_CORE_MODULE_CONSOLIDATION_PLAN.md` for the remaining phases.

> Scope note: this file is an architecture/acceptance checklist, not a current repository-wide build report. Use the comprehensive source-file map and current Git Tree for physical source inventory. A source entry records implementation presence only; it does not imply wiring, compilation, tests, device validation or performance acceptance.

## Canonical editor API

| Module | Source evidence | Assessment |
|---|---|---|
| `editor-api` | `engine/EditorEngine.kt`, `session/EditorSession.kt`, `document/EditorDocument.kt`, `command/EditorCommand.kt`, `model/EditorCursor.kt`, `facade/EditorFacade.kt`, language/encoding/extension/input/layout/LSP and `textboundary/TextBoundaryContracts.kt` | The sole public API package is `com.zerostudio.idea.editor.api`. The obsolete parallel `com.zerostudio.idea.editorcore.api` source set and its isolated test were removed. `facade/DefaultEditorFacade` provides orchestration for metadata lookup, selection/cursor mapping, UTF-8-safe range validation, word selection, append, replacement and end navigation through versioned document transactions and snapshot leases. The Unicode boundary addition defines grapheme/word/subword, delimiter and text-object provider contracts with bounded/versioned results; it does not include concrete Unicode/AST providers or command runtime wiring. This module is CONTRACT/API source, not a claim that the editor runtime is complete. Gradle validation remains required. |

## Architecture work still requiring implementation or verification

The following are acceptance areas, not claims that the corresponding modules currently contain no source:

1. **Document model:** verify logical document identity/revision, 64-bit coordinate conversions, authoritative snapshots, dirty-state tracking, atomic edit transactions and undo/redo semantics.
2. **Storage integration:** verify Piece Tree ownership, snapshot lifetime, history slice retention/release, lock ordering and concurrent access.
3. **Paging:** verify global page index, bounded window cache, pinning/eviction, prefetch, dirty-window safety, and long-line/page-boundary handling.
4. **Streaming IO:** verify incremental load/save, storage-provider abstraction, byte-preserving encoding/BOM/line-ending metadata and cancellation/failure handling.
5. **Recovery:** verify checkpoint creation, edit journal, crash recovery and recovery validation.
6. **Session/orchestration:** verify concrete `EditorEngine`/`EditorSession` implementations and lifecycle orchestration.
7. **Commands/events/input:** verify command registration/execution, typed domain event delivery, keyboard/IME/composition pipeline, selection and caret operation coordination.
8. **Viewport/layout/rendering/UI:** verify visible-range model, scrolling/folding coordination, incremental line layout/visual-row mapping, Compose rendering primitives and embeddable Compose editor host.
9. **Search/diff/decorations:** verify incremental whole-document cross-page search, diff coordinate mapping, and revision-aware diagnostics/search/diff decorations.
10. **Language/Tree-sitter/analysis/LSP:** verify language registration, parser/grammar lifecycle, incremental parse-tree integration, version-aware diagnostics/analysis, LSP model/transport/client integration and concrete ATS providers.
11. **Validation and acceptance:** run unit/instrumented tests, 100 MiB open/edit/save memory/performance benchmarks, byte-integrity tests, Unicode/invalid-byte tests, cross-page edit/search, long-line coverage, concurrent snapshot and cancellation/provider-failure tests.

## Required large-file acceptance gates

- One logical document across pages; 64-bit global byte offsets and explicit byte/UTF-16/code-point/line/visual coordinate mapping.
- No full-file `String`, `CharArray` or `ByteArray` materialization in the large-file path.
- Streaming load/save preserving encoding, BOM, LF/CRLF/CR distribution and final-newline state.
- Bounded page, syntax, layout and snapshot caches with explicit memory budgets.
- Stale asynchronous results rejected or safely rebased by revision.
- Full 100 MiB tests including multi-million-line and very-long-line files; byte-for-byte output integrity and Java Heap/Native Heap/RSS measurements.

## Recommended implementation sequence

1. Keep the canonical `editor-api` stable; complete lifecycle/error/resource-policy contracts and add focused facade contract tests without binding it to Compose or implementation modules.
2. Verify and complete document-model and Piece Tree integration, including revisioned transactions, snapshots and undo/redo.
3. Verify global paging/window cache and streaming byte-preserving IO.
4. Complete recovery journal/checkpoints and session orchestration.
5. Complete commands/events/input, then viewport/layout/rendering/Compose host.
6. Complete search/diff/language/ATS/analysis/LSP integrations.
7. Run Gradle validation and the 100 MiB acceptance suite before claiming production readiness.

## Editor API incremental implementation — 2026-12-11

The current `feat/sora-codeeditor-compose-api` branch adds a production input-contract hardening slice:

- `EditorInputState` now carries `EditorCursorSet`, preserving stable cursor IDs and single-/multi-cursor semantics instead of exposing the deprecated index-based `EditorCursorState`.
- IME composition validates paired and ordered document endpoints, active/inactive composition consistency, and UTF-16 selection bounds that do not split surrogate pairs.
- Commit, composing and paste event payloads are immutable `String` values. Key repeat counts, delete lengths, IME selection indices, pointer IDs and finite pointer coordinates are validated at construction.
- The input handler contract explicitly requires serialized state mutation and ordered composition processing; invalid input must be rejected before partial document mutation.
- Added focused input-contract tests for multi-cursor state, IME boundaries, stale composition, pointer identity/coordinates and key repeat counts.
- Added `DefaultEditorFacade` contract tests for append, atomic full-content replacement, optimistic version conflict behavior, word-boundary selection, and owned versus borrowed resource closure.

**Validation status:** source and test files were reviewed against the current public interfaces and JUnit 4.13.2 dependency. GitHub Actions Run #270 was created for the earlier head `bd57e42` and remains pending; the latest branch head has no completed validation result yet. No local Gradle execution has been performed. Do not treat this increment as build-verified until `./gradlew :editor-core:editor-api:testDebugUnitTest` completes successfully.



## Editor API text-boundary provider validation — 2026-12-11

Added `editor-api/textboundary/TextBoundaryResultValidation.kt` with production request/result consistency checks for Unicode segmentation, delimiter matching and text-object providers. The validators reject stale document revisions, mismatched ranges/carets, unrequested capabilities, result-budget violations, malformed truncation metadata, delimiter-pair mismatches, UTF-8 delimiter range-length errors, fallback-only delimiter matches when lexical evidence is required, and unrequested text-object modes/depth.

Focused JUnit coverage is in `TextBoundaryResultValidationTest.kt`. This is API validation logic, not a Unicode segmentation or syntax provider implementation. The exact branch-head Editor Core validation workflow is still required before marking BUILD/UNIT_TEST complete.

## Editor API lifecycle and fragment contracts — 2026-12-12

Updated three existing public contract sources:

- `document/DocumentLifecycle.kt`: documents bounded open-cache semantics, mutation-boundary read-only enforcement, output-only save transformations, exact snapshot-version save points, save-as source identity commit behavior, non-destructive reload conflicts, cancellation propagation and ownership transfer after open.
- `document/DocumentFragmentServer.kt`: makes fragment windows immutable, requires non-empty forward progress for non-empty requests, distinguishes complete from partial coverage, and defines lease close/read behavior, pinned-page invalidation, over-budget pinned cache behavior and server shutdown semantics.
- `document/EditorDocument.kt`: clarifies post-commit change-range coordinates, listener ordering/admission, snapshot concurrency, exact-version save results and snapshot ownership for save handlers.

Focused tests added: `DocumentLifecycleContractTest` and `DocumentFragmentContractTest`. These validate option and value invariants; interface lifecycle/concurrency behavior still requires implementation-level integration tests in the owning modules.

**Validation:** source review only. No Gradle test result is claimed until `:editor-core:editor-api:testDebugUnitTest` runs on this exact branch head.



## PR #615 lifecycle / fragment contracts — merged

**PR:** [#615](https://github.com/msmt2018/ZeroStudio/pull/615)  
**Merge commit:** `19cdbb82df9246a9945bbd0540ed519af0a0e12a`  
**Status:** merged into `main`.

The merged change strengthens the public API contracts in:

- `editor-api/document/DocumentLifecycle.kt`
- `editor-api/document/DocumentFragmentServer.kt`
- `editor-api/document/EditorDocument.kt`

It also adds `DocumentLifecycleContractTest` and `DocumentFragmentContractTest`. These tests exist in source; they were not executed by the PR's failed validation run.

**Historical CI result:** Actions Run #709 failed at `:editor-core:editor-api:compileDebugKotlin` because `EditorFeatureContracts.kt` referenced unresolved `immutableMap`, `immutableList` and `immutableSet` symbols. The new lifecycle/fragment tests were not reached. The merge must not be interpreted as a successful build or test result.

## Historical document-model increment — PR #616 merged into main

**Historical branch:** `feat/document-model-coordinate-bridge`  
**PR:** [#616](https://github.com/msmt2018/ZeroStudio/pull/616), merged via `7d3166ccb31a43b6a8080861678a381417add28f`.  
**Branch creation base:** `928c05912d364185c7e74e0cf035f2355bdfc3ec`. This subsection records the original P1 slice; the current five-file inventory and current integration state are recorded in the main audit update above.

Production sources added:

- `document-model/DocumentCoordinateBridge.kt`: version-bound bidirectional conversion between canonical UTF-8 byte offsets and Piece Tree UTF-16 offsets, plus explicit UTF-8/16/32 line-column conversion. Scalar, surrogate-pair, CRLF and stale-index checks delegate to the Piece Tree coordinate index.
- `document-model/DocumentRevisionState.kt`: immutable document revision, generation, savepoint and external-change state transitions. Savepoints use opaque HistoryPosition identities rather than document versions, so undo/redo can return to a saved state; older asynchronous save completions cannot move the savepoint backwards; stale external observations/acknowledgements cannot overwrite newer state; reload advances the logical version.

Tests added:

- `DocumentCoordinateBridgeTest.kt`: UTF-8/16/32 conversion, supplementary scalars, CRLF boundaries, stale index and constructor-version mismatch.
- `DocumentRevisionStateTest.kt`: commit/savepoint behavior, out-of-order save completion, external observation ordering, stale acknowledgement and reload version progression.

**Historical validation note:** the PR branch source/test files were not validated on that historical head. For current main validation status, use the exact-head CI evidence in the main audit update above; document-model targeted BUILD/UNIT_TEST remain UNVERIFIED.


## Main branch audit update — 2026-12-12

**Historical audited HEAD:** `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`.

The main branch now contains the merged document-model and editor-event increments; historical branch-only wording in earlier sections must not be used to infer current main contents.

| Module | Current source inventory | Current assessment |
|---|---|---|
| `:editor-core:document-model` | 5 production Kotlin files + 5 test Kotlin files | SOURCE / TEST SOURCE; owner migration and public facade wiring pending |
| `:editor-core:editor-runtime` (editor-event component) | 3 production Kotlin files + 1 test Kotlin file under `src/{main,test}/.../editorcore/event/` | SOURCE / TEST SOURCE; adapter present, document/session producers pending; not a standalone Gradle module |
| `:editor-core:document-storage` | Piece Tree buffer/snapshot/index, PieceTreeEditorDocument owner and fragment server remain | Existing authoritative storage; owner and fragment migration pending |
| `:editor-core:document-paging` | PieceTreePageCache + unit test | Partial cache implementation; fragment lease consolidation pending |
| `:editor-core:paged-document-engine` | state model/state machine + unit test | State foundation only; request orchestration not WIRED |
| `:editor-core:editor-analysis` | DocumentSymbolResolverImpl + unit test | Symbol provider routing only; concrete Tree-sitter/ATS providers pending |
| `:editor-core:editor-compose` / `:sora-editor` | SoraCodeEditor AndroidView host and Sora adapter | Transitional host; not the final native Compose editor |

### Exact-head CI evidence

- Actions Core Validation run #383 (`48932481565`) on this HEAD failed while compiling Material3 Compose renderer/instrumentation test sources: unresolved `assertDoesNotExist`. The isolated Actions Core JVM verification step succeeded.
- Build Android APK run #3313 (`48932481597`) on this HEAD failed at `:editor-core:sora-editor:compileDebugKotlin`: unresolved `collection`, `IntSet`, `MutableIntList` and generated/resource `R` references. Native PuppyGit library build steps succeeded; instrumentation and APK artifact upload were skipped.
- These failures do not establish that document-model/editor-event tests themselves fail; they establish that full current-head validation has not passed. Their module BUILD/UNIT_TEST status remains UNVERIFIED until exact-head targeted jobs succeed.

### Remaining acceptance

No 100 MiB end-to-end device/performance evidence is present. Do not mark the editor production-ready until the public document owner, page lease ownership, event producer path, streaming byte-preserving I/O, native Compose input/rendering, exact-head tests and device benchmarks are complete.


## Main branch re-audit — 2026-12-12

**Latest main HEAD:** `5f7c27b1cac06b3b918391f276a6c170f7d429f4`. The Editor Core physical source inventory baseline is `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`; ten subsequent main commits changed documentation only.

- The editor-event adapter is physically owned by `:editor-core:editor-runtime`; `:editor-core:editor-event` is not a registered standalone Gradle project.
- Actual production files: `EditorDomainEvent.kt`, `EditorEventBus.kt`, `EditorEventHub.kt`; actual test file: `EditorEventHubTest.kt`, all under `editor-core/editor-runtime/src/`.
- The adapter depends on the shared `:flow-event:flow-event-core`; no second bus is introduced.
- Document/session producer wiring remains pending. DocumentChanged must be emitted only after the authoritative document transaction commits.
- Current main Flow Event Core #322 and Editor Core/Flow Event #846 both failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence`; tests did not run. Build Android APK #3352 is in progress. No exact-head Editor Runtime build/test success is recorded.
- Earlier #383/#3313 failures and #398/#3342 run states belong to earlier HEADs and are historical, not the latest HEAD result.


## PR #634 — A7 viewport demand and transient page-load budget increment

Current persistent branch: `feat/editor-renderer-flow-event-expansion`.

Added 4 production Kotlin files in `:editor-core:document-paging`:
- `PageLoadReservation.kt` — idempotent temporary decoded-memory reservation.
- `PageLoadByteBudget.kt` — FIFO weighted admission, cancellation-safe waiters, configurable queue cap (default 1,024), close semantics and statistics.
- `ViewportPageDemandAdapter.kt` — converts a revision-bound measured viewport range to prefetch demand and excludes all visible pages.
- `PagePrefetchDemandController.kt` — owns latest per-session demand and replaces it by monotonic generation.

Modified production files:
- `PagePrefetchCacheCoordinator.kt` — reserves a conservative 2× UTF-8 extent for decoded UTF-16 memory before snapshot acquisition/read; releases on admission, failure or cancellation; exposes load-budget diagnostics.
- `PagePrefetchPolicy.kt` — caps each demand at 4,096 page identities.

Added JVM test sources:
- `PageLoadByteBudgetTest.kt`
- `ViewportPageDemandAdapterTest.kt`
- `PagePrefetchDemandControllerTest.kt`
- Extended `PagePrefetchPolicyTest.kt` with the hard-cap regression.

Status: SOURCE / TEST SOURCE. No exact-head Gradle compile or unit-test pass is asserted. Real Compose viewport callback/PDE attach lifecycle wiring, legacy fragment-server/cache consolidation, integration, device and 100 MiB performance evidence remain open.

Demand replacement race hardening: `PagePrefetchDemandController` now cancels the previous job synchronously before starting the replacement lazy job and joins the prior job before executing. Added a rapid-submit regression test. Isolated Kotlin compiler/runtime checks of the byte-budget and controller logic passed using the local Kotlin compiler and coroutines runtime; this is not a Gradle module build or JUnit execution and does not raise BUILD / UNIT_TEST status.


## Flow Event committed transaction producer boundary — 2026-12-15

- `:editor-core:editor-api` now defines immutable `CommittedDocumentTransaction` and `EditorDocument.addCommittedTransactionListener`.
- `PieceTreeEditorDocument` publishes the richer record after each successful apply and after undo/redo. Apply records preserve base-revision edits and correctly transformed post-commit ranges; undo/redo publish an explicit full-replacement record.
- `EditTransaction` accepts optional caller transaction, operation and editor-instance correlation metadata. Missing transaction IDs are generated by the document owner at commit.
- This is the authoritative editor-api/document-engine callback boundary. The runtime adapter that converts these records into `:flow-event:flow-event-editor` `CommittedTransactionInput` and manages stream generation/overflow recovery remains pending.
- No Editor test source was added in this increment. The code has not been compile-verified by this documentation update.


## Flow Event Editor Runtime integration — 2026-12-15

The Editor Runtime now owns the producer lifecycle for the authoritative committed-transaction bridge through `EditorDocumentStreamRuntime`. The owner creates a new StreamGeneration, seeds a bounded stream from the committed source cursor, registers/replaces the stream, starts one adapter collector, and closes producer/stream/Journal resources in lifecycle order. Durable Journal implementation, snapshot/resync projection wiring and concrete consumer migration remain pending. No Editor test source or test plan was added. Exact-head build status remains unverified.
