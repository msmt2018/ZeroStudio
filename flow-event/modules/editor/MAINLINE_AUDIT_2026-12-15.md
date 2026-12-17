# Flow Event Editor mainline audit — 2026-12-15

## Confirmed merge state

- PR: [#640](https://github.com/msmt2018/ZeroStudio/pull/640) — `feat(flow-event-editor): add production document change foundation`
- State: merged
- Merge commit: `b167544a4b1ad455c397de64dcc17a0f67358f3f`
- Audit base main HEAD: `d40762ae98356eecf7f81cf79d2f54a6780157fb`
- Audit branch: `docs/flow-event-editor-mainline-audit`

## Scope that is now mainline

PR #640 included the first 15 Editor production Kotlin sources and associated Flow Event Core, Sora, Lifecycle Android adapter and plugin repository-order build repairs. The merge does not establish real editor engine/Sora/FileWatcher integration, durable Journal storage, or a passing exact-head build.

## Completed mainline audit and next production work

1. COMPLETE: recursive main Git Tree inventory captured at 140 blobs; current PR #644 subtree was 128 blobs at the cleanup checkpoint and is now 129 blobs with `truncated=false`.
2. COMPLETE: 12 superseded paths removed after source/reference review; 129 implementation ledger paths match the current PR subtree.
3. COMPLETE: overall plan, Editor module plan, source map, integration map, inventory and README updated to distinguish historical PR #639/#640 from current PR #644.
4. IN PROGRESS: authoritative editor-api committed transaction callback, PieceTree publisher, bounded editor-runtime Flow source/binding and generation allocator are implemented; stream registry orchestration, durable Journal/payload retention, snapshot/resync, Sora/DocumentProvider/FileWatcher, renderer and parser/LSP consumers remain.
5. IN PROGRESS: production development continues on PR #644 in batches of at least five files.
6. GATE CLOSED: no Editor test-source planning or implementation until all production source responsibilities are implemented and reviewed.

## Evidence and limits

PR metadata confirms merge. This audit record does not claim workflow success. Exact-head CI run conclusions must be separately read from Actions and logged with run ID, SHA, result and scope.

## Follow-up: exact Editor source-tree reconciliation

- Exact main/base: `d40762ae98356eecf7f81cf79d2f54a6780157fb`.
- Recursive Editor Kotlin subtree: `051479ed5a98e23a811332370ab1d11595ed7c70`, 140 blobs, not truncated.
- The 129-row implementation ledger is a strict subset of the actual PR-head tree; all 129 ledger paths exist.
- Twelve additional files were inspected at source level and removed from the PR #644 branch: overlapping publisher/subscriber APIs, an obsolete change batch/processor cluster, duplicate version/Journal models, a UTF-16 range model conflicting with canonical UTF-8 byte-offset editor-api, and a second EditorInstance state store conflicting with EditorSession ownership. Repository code search found no production consumers outside the removed obsolete cluster.
- Twelve superseded files were deleted from the PR #644 branch after reference review; the main baseline remains unchanged until PR #644 merges.
- The frozen main inventory records 140 paths; the PR branch contained 128 after 12 removals and now contains 129 after adding DocumentConsumerId. The source map and implementation ledger now both describe the 129-file PR head and preserve the 140-file main baseline as historical evidence.
- This audit now includes production source changes. It does not claim compilation, integration, CI or tests passed.


## PR #644 production implementation update

- Added `CommittedDocumentTransaction` and the `EditorDocument.addCommittedTransactionListener` contract.
- `PieceTreeEditorDocument` now publishes immutable records after successful apply/undo/redo; post-commit ranges are transformed into resulting UTF-8 byte coordinates, callbacks are ordered through a bounded notification queue and listener registration is version-fenced.
- Added `EditorDocumentCommittedTransactionSource`, which maps editor-api commits into `CommittedTransactionInput`, registers before sampling the initial revision, uses bounded callback admission, and emits explicit full-replacement transitions for undo/redo or payload-budget overflow.
- Added `EditorDocumentFlowEventBinding`, which validates dispatcher document/generation/initial cursor, owns adapter teardown and drains queued records on graceful close.
- Added `DocumentStreamGenerationAllocator`, a process-wide monotonic generation primitive. Durable deployments must restore its high-water mark from persistent metadata.
- Added the editor-runtime dependency on `:flow-event:flow-event-editor`.
- Current PR #644 Editor subtree: `bbac90587e458ec63083d8be8715e3eae9c7f306` (129 blobs, `truncated=false`).
- Exact PR #644 head compilation and tests remain unverified. No Editor test sources were added.


## PR #644 Runtime producer lifecycle increment

The PR branch now adds four production integration files under `:editor-core:editor-runtime`: `EditorDocumentJournalFactory`, `EditorDocumentStreamRuntimeConfig`, `EditorDocumentStreamSession`, and `EditorDocumentStreamRuntime`. They are external Runtime owners and do not change the reconciled 128-file Editor protocol subtree. The Runtime now has explicit open/replace/close/closeAll orchestration and generation/registry ownership. This does not complete durable Journal/payload retention, snapshot/resync consumer wiring or concrete Editor consumers. No Editor test sources were added. Compilation remains unverified.


## Current PR-head inventory refresh — 2026-12-15

The exact Editor subtree now has 129 Kotlin blobs (`bbac90587e458ec63083d8be8715e3eae9c7f306`, `truncated=false`). The added `identity/DocumentConsumerId.kt` is included in the 129-row implementation ledger. The original 128-file state is retained as the cleanup checkpoint; the 140-file main baseline and twelve removed paths remain historical audit data.


## Exact-head compile compatibility correction — 2026-12-15

The exact PR #644 workflow run **49445241008** (head `97792ceb9fc6e23f63b9d249075704e2a2e77479`) reached Kotlin compilation and failed because an existing `DefaultEditorFacadeTest.FakeDocument` implementation does not implement the newly added `EditorDocument.addCommittedTransactionListener` member. No test source was modified. The Editor API now supplies an explicit default implementation that throws `UnsupportedOperationException` for document owners that have not implemented committed-transaction notifications; production owners that support the Flow Event bridge must override it. This preserves source compatibility without silently returning a no-op subscription or claiming notification support. Re-run exact-head production verification before marking this correction complete. This is a compile-compatibility repair only; it does not open the Editor test-source gate.
