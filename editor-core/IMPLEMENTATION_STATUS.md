# editor-core implementation inventory and progress

> Scope note: this file is an architecture/acceptance checklist, not a current repository-wide source inventory or build report. Only the `editor-api` entry below was refreshed during the duplicate-source cleanup. Do not treat older module-presence assumptions as current evidence; inspect each module's current `src/main` and tests before assigning implementation status.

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


## PR #615 lifecycle / fragment contract reconciliation — 2026-12-12

**Branch:** `feat/editor-api-p1-lifecycle-fragment-contracts`  
**HEAD:** `ef8aca6886b98eb7bae5f6ce49b7229003e2e98a`  
**PR:** Draft #615; base `main`; not merged.

### Reconciled status

| Item | Status | Evidence / boundary |
|---|---|---|
| `document/DocumentLifecycle.kt` | API complete | Open/save/save-as/reload/external change policies, ownership and cancellation contracts |
| `document/DocumentFragmentServer.kt` | API complete | Immutable contiguous windows, progress/completeness and lease/cache lifecycle contracts |
| `document/EditorDocument.kt` | API complete | Snapshot, transaction, listener ordering and exact-version save contracts |
| `DocumentLifecycleContractTest.kt` | TEST source complete; execution blocked | New JUnit source exists; CI did not reach test task |
| `DocumentFragmentContractTest.kt` | TEST source complete; execution blocked | New JUnit source exists; CI did not reach test task |
| Gradle compile / unit tests | FAILED / not verified | Run #709 fails at editor-api Kotlin compile before tests |
| Piece Tree owner / paging / streaming IO / 100 MiB acceptance | NOT IMPLEMENTED by this PR | Remain owned by document-storage, document-model, document-paging and document-io |

### CI failure details

GitHub Actions **Editor Core API Validation #709** (Run ID `48868035211`) completed with failure. JDK 21, Gradle 9.6 and Android SDK setup succeeded. The failing task is `:editor-core:editor-api:compileDebugKotlin`; Kotlin reports unresolved `immutableMap`, `immutableList` and `immutableSet` references in `features/EditorFeatureContracts.kt` (around lines 439–635). This file is not among PR #615's changed files. The added lifecycle and fragment test classes were not executed. Treat this as a compile blocker in the PR merge tree and rerun all validation after the helper issue is fixed.

No PR review submissions or inline review threads were returned. Keep PR #615 in Draft; do not mark BUILD or UNIT_TEST as passed.
