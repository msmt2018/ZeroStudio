# Flow Event Editor mainline audit — 2026-12-15

## Confirmed merge state

- PR: [#640](https://github.com/msmt2018/ZeroStudio/pull/640) — `feat(flow-event-editor): add production document change foundation`
- State: merged
- Merge commit: `b167544a4b1ad455c397de64dcc17a0f67358f3f`
- Audit base main HEAD: `d40762ae98356eecf7f81cf79d2f54a6780157fb`
- Audit branch: `docs/flow-event-editor-mainline-audit`

## Scope that is now mainline

PR #640 included the first 15 Editor production Kotlin sources and associated Flow Event Core, Sora, Lifecycle Android adapter and plugin repository-order build repairs. The merge does not establish real editor engine/Sora/FileWatcher integration, durable Journal storage, or a passing exact-head build.

## Required next audit

1. Enumerate the actual `flow-event-editor/src/main/kotlin` tree recursively from GitHub Git Trees; record each path and blob SHA.
2. Reconcile every production target in `EDITOR_EVENT_SOURCE_MAP_STATUS.md` with the actual tree. Remove duplicate targets, resolve owner/package discrepancies, and mark each item using evidence-backed statuses.
3. Cross-check the production plan for stale “module empty / only first 15 files” statements, keeping historical chronology distinct from current status.
4. Trace the integration owners: editor-api committed transaction authority, EditorSession and EditorInstance lifecycle, Sora adapter, DocumentProvider/FileWatcher external mutation reconciliation, durable Journal backend, renderer visible-range consumer and parser/LSP cancellation.
5. Continue production source development only after the tree/plan reconciliation, in increments meeting the user’s minimum 5-file development threshold.
6. Do not plan or add Editor test sources until the full production source map and implementation plan are complete and reviewed.

## Evidence and limits

PR metadata confirms merge. This audit record does not claim workflow success. Exact-head CI run conclusions must be separately read from Actions and logged with run ID, SHA, result and scope.

## Follow-up: exact Editor source-tree reconciliation

- Exact main/base: `d40762ae98356eecf7f81cf79d2f54a6780157fb`.
- Recursive Editor Kotlin subtree: `051479ed5a98e23a811332370ab1d11595ed7c70`, 140 blobs, not truncated.
- The prior 128-row implementation ledger is a strict subset of the actual tree; all 128 ledger paths exist.
- Twelve additional files were inspected at source level and removed from the PR #644 branch: overlapping publisher/subscriber APIs, an obsolete change batch/processor cluster, duplicate version/Journal models, a UTF-16 range model conflicting with canonical UTF-8 byte-offset editor-api, and a second EditorInstance state store conflicting with EditorSession ownership. Repository code search found no production consumers outside the removed obsolete cluster.
- No file was deleted in this audit. The 12 files are marked REVIEW_REQUIRED pending call-site migration and canonical API selection.
- The frozen main inventory records 140 paths; the PR branch contains 128 after 12 removals. The source map and implementation ledger now both describe the 128-file PR head and preserve the 140-file main baseline as historical evidence.
- This is documentation/source-ownership reconciliation only. It does not claim compilation, integration, CI or tests passed.
