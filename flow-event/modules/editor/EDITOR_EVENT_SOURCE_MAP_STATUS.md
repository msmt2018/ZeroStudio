# Editor Flow Event Production Source Map and Status

Baseline: 2026-12-15. Target package: com.zerostudio.idea.flow.event.editor. This is a target map, not a claim that files exist. No test source is listed.

Legend: EXISTING = inspected repository source; INTEGRATION = owned by another module; TARGET = production file pending; DEFERRED = requires a real external owner. `IMPLEMENTED_SOURCE_UNVERIFIED` means the path is in the implementation ledger but source/compile/integration are not verified. `REMOVED_IN_PR644` means the path exists in Git Tree but overlaps an API, coordinate model or state owner and must not be treated as a canonical implementation until disposition is recorded.

## Existing external owners

- EXISTING: flow-event-core Event, EventTopic, Publisher, Subscriber, Envelope, Metadata, Scope, SubscriptionHandle.
- EXISTING: flow-event-contracts common Identifiers.kt.
- INTEGRATION: editor-core/editor-api EditorTypes.kt (editor-api IDs/version/UTF-8 byte ranges).
- INTEGRATION: editor-core/editor-api EditorDocument.kt (snapshots, transactions, commits, save/history).
- INTEGRATION: editor-core/editor-api EditorSession.kt (canonical state StateFlow).
- INTEGRATION: editor-core/editor-runtime EditorDomainEvent.kt / EditorEventBus.kt / EditorEventHub.kt (coarse event facade).
- INTEGRATION: flow-event-runtime Hub/Domain/scope owners.
- DEFERRED: durable Storage journal adapter and external payload retention; concrete Android/Sora, DocumentProvider and FileWatcher producers.
- INTEGRATION: `editor-core/editor-runtime` now owns producer and generic consumer lifecycles; see the external Runtime ledger below.

## Target production tree

```text
flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/
├── api/ EditorEventPublisher.kt, EditorEventSubscriber.kt, EditorProtocolCapabilities.kt,
│        EditorEventAdapter.kt, EditorDocumentLifecycleTopics.kt,
│        EditorDocumentLifecycleEventAdapter.kt, EditorChangePublisher.kt, EditorChangeSubscriber.kt,
│        EditorEventTopics.kt, EditorInteractionTopics.kt, EditorRenderTopics.kt,
│        EditorLanguageTopics.kt, EditorIntelligenceTopics.kt, EditorStructureTopics.kt,
│        EditorSearchTopics.kt, EditorHistoryTopics.kt, EditorPersistenceTopics.kt,
│        EditorFormattingTopics.kt, EditorFileTopics.kt
├── identity/ DocumentConsumerId.kt, DocumentRevision.kt, DocumentSequence.kt, StreamGeneration.kt,
│             DocumentMetadataRevision.kt, EditorViewRevision.kt, LanguageConfigRevision.kt,
│             TransactionId.kt, EditorProtocolIdentityMapper.kt
├── model/ DocumentChange.kt, DocumentChangeBatch.kt, EditorPayloadLimits.kt,
│          Utf8ByteLength.kt, TransactionPayloadBudget.kt, DocumentSnapshotDescriptor.kt,
│          TextEditDescriptor.kt, TextByteRange.kt, ChangePayloadReference.kt, ChangePayloadStore.kt,
│          CommitOrigin.kt
├── transaction/ CommittedTransactionInput.kt, CommittedTransactionMapper.kt,
│               TransactionRecordValidator.kt, TransactionOrdering.kt,
│               TransactionBatcher.kt
├── journal/ DocumentChangeJournal.kt, JournalEntry.kt, JournalCursor.kt,
│            JournalReplayPage.kt, JournalReplayRequest.kt, JournalReplayOutcome.kt,
│            JournalReplayCoordinator.kt, JournalCheckpoint.kt, JournalIntegrity.kt,
│            JournalRetentionPolicy.kt, InMemoryDocumentChangeJournal.kt,
│            JournalStorageAdapter.kt, JournalAppendResult.kt
├── stream/ DocumentChangeStream.kt, DocumentStreamConfig.kt, DocumentStreamState.kt,
│           DocumentStreamRegistry.kt, DocumentChangeDispatcher.kt,
│           DocumentConsumerCursor.kt, DocumentConsumerRegistration.kt,
│           DocumentStreamClosePolicy.kt, DocumentStreamConsumerCursorRebaser.kt, EditorStreamHandle.kt
├── processor/ DocumentChangeProcessor.kt, DocumentChangeApplier.kt, ChangeApplyResult.kt, DocumentRecoveryRequirement.kt,
│              ChangeContinuityValidator.kt, DuplicateChangeGuard.kt,
│              RevisionGapDetector.kt, ConsumerRevisionState.kt
├── recovery/ DocumentSnapshotProvider.kt, DocumentSnapshotLease.kt, DocumentSnapshotInstaller.kt,
│             DocumentResyncRequest.kt, DocumentResyncSession.kt,
│             DocumentResyncCoordinator.kt, DocumentConsumerCursorRebaser.kt, ExternalChangeReconciler.kt,
│             SnapshotRevisionValidator.kt, ResyncResult.kt
├── interaction/ EditorInteractionEvents.kt, EditorInputCompositionEvents.kt,
│               EditorCursorEvents.kt, EditorSelectionEvents.kt, EditorViewportEvents.kt
├── rendering/ EditorLayoutEvents.kt, EditorRenderEvents.kt, EditorVisualEvent.kt, LayoutRevision.kt, RenderGeneration.kt,
│             RenderRevisionGate.kt, RenderInvalidationCoalescer.kt,
│             VisibleRangeSubscription.kt
├── language/ EditorLanguageEvents.kt, LexerParserEvents.kt, SyntaxHighlightEvents.kt,
│             SemanticTokenEvents.kt, DiagnosticEvents.kt, AnalysisRevisionGate.kt
├── intelligence/ EditorIntelligenceEvents.kt, CompletionEvents.kt,
│                HoverNavigationEvents.kt, CodeActionEvents.kt
├── search/ EditorSearchEvents.kt, EditorReplaceEvents.kt, EditorIndexInvalidation.kt
├── structure/ EditorStructureEvents.kt, EditorFoldingEvents.kt, EditorSymbolEvents.kt, EditorNavigationEvents.kt
├── file/ EditorFileEvents.kt
├── formatting/ EditorFormattingEvents.kt
├── history/ EditorHistoryEvents.kt, HistoryRevisionMapper.kt, UndoRedoCommitBridge.kt
├── projection/ EditorSessionStateSource.kt, EditorSessionStateProjection.kt
├── save/ EditorSaveEvents.kt, SaveRevisionTracker.kt, DocumentSaveCoordinator.kt,
│         DocumentSaveEventBridge.kt
├── lifecycle/ DocumentEventScope.kt, EditorInstanceEventScope.kt,
│              EditorDocumentLifecycleEvents.kt

```

## Implementation ledger

### Implemented production files

| Status | File | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentConsumerId.kt | stable identity for one active document-stream consumer registration |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentRevision.kt | monotonic committed content revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentSequence.kt | per-document stream sequence |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/StreamGeneration.kt | producer lifetime generation |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/TransactionId.kt | transaction identity |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/EditorProtocolIdentityMapper.kt | Contracts identity bridge without Android dependency |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TextByteRange.kt | canonical UTF-8 byte range |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/ChangePayloadReference.kt | immutable large payload reference with SHA-256 digest |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/ChangePayloadStore.kt | bounded payload lease/read/full-integrity verification contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TextEditDescriptor.kt | bounded inline/reference edit descriptor |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/CommitOrigin.kt | transaction origin classification |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/DocumentChange.kt | immutable post-commit event and range-order validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/EditorPayloadLimits.kt | hard inline UTF-8 payload ceiling |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/Utf8ByteLength.kt | allocation-free UTF-8 byte counting |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorEventTopics.kt | stable typed change topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorChangePublisher.kt | Core typed publisher adapter |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorChangeSubscriber.kt | document-scoped Flow collector adapter |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorEventPublisher.kt | generic typed scoped Core publisher |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorEventSubscriber.kt | generic typed scoped Flow subscriber |
| IMPLEMENTED_SOURCE_UNVERIFIED | lifecycle/EditorInstanceEventScope.kt | editor-instance scope mapping |
| IMPLEMENTED_SOURCE_UNVERIFIED | lifecycle/DocumentEventScope.kt | stable document scope mapping |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/ConsumerRevisionState.kt | per-consumer document cursor and sync state |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/RevisionGapDetector.kt | sequence/revision gap classification |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/DuplicateChangeGuard.kt | exact last-transaction duplicate recognition |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/ChangeContinuityValidator.kt | identity/generation/revision/sequence gate |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/ChangeApplyResult.kt | explicit projection outcome contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/DocumentChangeApplier.kt | atomic consumer projection boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/DocumentChangeProcessor.kt | serialized apply, journal replay and snapshot cursor install |
| IMPLEMENTED_SOURCE_UNVERIFIED | processor/DocumentRecoveryRequirement.kt | minimum recovery cursor request |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/DocumentSnapshotDescriptor.kt | immutable snapshot identity and size metadata |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentSnapshotLease.kt | bounded byte-range snapshot lease |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentSnapshotProvider.kt | snapshot acquisition SPI |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentResyncRequest.kt | correlated bounded recovery request |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/ResyncResult.kt | explicit recovery outcomes |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/SnapshotRevisionValidator.kt | document/generation/revision/sequence validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentResyncSession.kt | legal resync state transitions |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentSnapshotInstaller.kt | atomic projection replacement boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentResyncCoordinator.kt | timeout, lease cleanup and snapshot installation |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/EditorViewRevision.kt | per-instance view state revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | interaction/EditorInteractionEvents.kt | ephemeral interaction event root |
| IMPLEMENTED_SOURCE_UNVERIFIED | interaction/EditorCursorEvents.kt | bounded multi-cursor state facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | interaction/EditorSelectionEvents.kt | bounded selection state facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | interaction/EditorViewportEvents.kt | viewport, visible range and scroll facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | interaction/EditorInputCompositionEvents.kt | bounded transient IME composition facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorInteractionTopics.kt | typed interaction topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/LayoutRevision.kt | monotonic per-instance layout revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/RenderGeneration.kt | latest-frame generation identity |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/EditorVisualEvent.kt | typed layout/render event root |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/EditorLayoutEvents.kt | versioned layout invalidation/results |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/EditorRenderEvents.kt | versioned render invalidation/results |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/RenderRevisionGate.kt | stale async frame commit rejection |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/RenderInvalidationCoalescer.kt | bounded latest-generation range merge |
| IMPLEMENTED_SOURCE_UNVERIFIED | rendering/VisibleRangeSubscription.kt | distinct viewport-to-visible-range Flow |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorRenderTopics.kt | typed layout/render topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/LanguageConfigRevision.kt | parser/language configuration revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/EditorLanguageEvents.kt | language mode/configuration facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/LexerParserEvents.kt | versioned lexer/parser lifecycle facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/SyntaxHighlightEvents.kt | incremental highlight invalidation/batch facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/SemanticTokenEvents.kt | semantic token range facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/DiagnosticEvents.kt | immutable diagnostic summary facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | language/AnalysisRevisionGate.kt | latest-request stale analysis gate |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorLanguageTopics.kt | typed language/analysis topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | search/EditorSearchEvents.kt | query lifecycle without query-text leakage |
| IMPLEMENTED_SOURCE_UNVERIFIED | search/EditorReplaceEvents.kt | post-commit replace transaction fact |
| IMPLEMENTED_SOURCE_UNVERIFIED | search/EditorIndexInvalidation.kt | range-scoped index invalidation |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorSearchTopics.kt | typed search topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | history/EditorHistoryEvents.kt | undo/redo/checkpoint/truncation facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | history/HistoryRevisionMapper.kt | editor version to history revision mapping |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorHistoryTopics.kt | typed history topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | save/EditorSaveEvents.kt | revision-specific save lifecycle facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | save/SaveRevisionTracker.kt | current-vs-saved revision dirty tracking |
| IMPLEMENTED_SOURCE_UNVERIFIED | save/DocumentSaveCoordinator.kt | serialized exact-revision save operations |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorPersistenceTopics.kt | typed save topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | formatting/EditorFormattingEvents.kt | expected-revision format transaction facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorFormattingTopics.kt | typed formatting topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | file/EditorFileEvents.kt | file association and external-change facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorFileTopics.kt | typed file topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | intelligence/EditorIntelligenceEvents.kt | request failure/cancellation facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | intelligence/CompletionEvents.kt | versioned completion request/result/apply facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | intelligence/HoverNavigationEvents.kt | hover/definition/reference facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | intelligence/CodeActionEvents.kt | code action request/result/commit facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorIntelligenceTopics.kt | typed code intelligence topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | structure/EditorStructureEvents.kt | structural event root |
| IMPLEMENTED_SOURCE_UNVERIFIED | structure/EditorFoldingEvents.kt | folding region/state facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | structure/EditorSymbolEvents.kt | outline/breadcrumb facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | structure/EditorNavigationEvents.kt | jump/navigation history facts |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorStructureTopics.kt | typed structure/navigation topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamConfig.kt | bounded batch count, inline-byte and structural-item budgets |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamState.kt | stream lifecycle, cursor and backpressure state |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentConsumerCursor.kt | per-collector applied cursor |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentConsumerRegistration.kt | stream-owned consumer registration |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamClosePolicy.kt | drain/immediate shutdown policy |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentChangeStream.kt | bounded shared per-document delta Flow |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentChangeDispatcher.kt | explicit publish/tryPublish admission facade |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamRegistry.kt | document stream lifecycle and generation replacement registry |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentConsumerCursorRebaser.kt | recovery-to-stream cursor bridge contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamConsumerCursorRebaser.kt | snapshot cursor rebase adapter |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalCursor.kt | independent journal replay cursor |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalIntegrity.kt | SHA-256 event metadata/inline payload digest |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalEntry.kt | immutable journal record |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalRetentionPolicy.kt | bounded entry/byte retention |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalAppendResult.kt | explicit append admission/rejection |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalReplayPage.kt | bounded cursor replay result/page |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalCheckpoint.kt | snapshot/journal checkpoint contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/DocumentChangeJournal.kt | cursor-addressable journal SPI and document-to-journal cursor lookup |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/ChangePayloadRetention.kt | immutable payload pin contract and per-transaction unique reference validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/InMemoryDocumentChangeJournal.kt | bounded volatile journal implementation |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalStorageAdapter.kt | crash-consistent durable storage SPI with cursor lookup |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalReplayRequest.kt | bounded page replay request |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalReplayOutcome.kt | replay, snapshot and retry outcomes |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalReplayCoordinator.kt | integrity-checked replay to stream head |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorProtocolCapabilities.kt | runtime reliability/limit capability declaration |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorEventAdapter.kt | committed editor-api transaction to L3 stream adapter |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentMetadataRevision.kt | independent document metadata revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionBatcher.kt | contiguous bounded transaction batching |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/EditorStreamHandle.kt | lifecycle-owned collector, state-gap monitor and recovery handoff |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/ExternalChangeReconciler.kt | external file snapshot reconciliation orchestration |
| IMPLEMENTED_SOURCE_UNVERIFIED | history/UndoRedoCommitBridge.kt | explicit undo/redo commit event bridge |
| IMPLEMENTED_SOURCE_UNVERIFIED | save/DocumentSaveEventBridge.kt | revision-specific save lifecycle publisher |
| IMPLEMENTED_SOURCE_UNVERIFIED | lifecycle/EditorDocumentLifecycleEvents.kt | document lifecycle facts and versioned metadata state |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorDocumentLifecycleTopics.kt | typed document lifecycle topic |
| IMPLEMENTED_SOURCE_UNVERIFIED | api/EditorDocumentLifecycleEventAdapter.kt | document-scoped lifecycle Flow publisher |
| IMPLEMENTED_SOURCE_UNVERIFIED | projection/EditorSessionStateSource.kt | read-only EditorSession StateFlow boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | projection/EditorSessionStateProjection.kt | supervised cursor/selection/viewport StateFlow projection |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionInput.kt | immutable committed callback boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionMapper.kt | maps validated commit input to event |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionRecordValidator.kt | revision/identity/range/budget validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionOrdering.kt | deterministic base/post-commit range order |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TransactionPayloadBudget.kt | aggregate inline payload accounting |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/DocumentChangeBatch.kt | bounded ordered batch preserving transaction boundaries |



Implemented production sources (130 files). Every row marked IMPLEMENTED_SOURCE_UNVERIFIED is committed, but has not been compile-verified. Remaining files in the target tree are TARGET. External owners remain EXISTING/INTEGRATION/DEFERRED. A target becomes implemented only when the exact production file is committed and its API has a defined producer/consumer. Interfaces without real callers are not complete. No placeholder/no-op/demo source is accepted. Tests remain outside this map until the production source-map closure gate.


Batch-bound refinement: DocumentChangeBatch now enforces aggregate limits of 256 committed transactions, 16,384 edit descriptors, 16,384 changed ranges and 256 KiB inline UTF-8 payload. Per-transaction limits remain independently enforced. These are explicit admission ceilings, not measured optimal capacities; production tuning remains a later benchmark decision.


## External integration targets (not part of flow-event-editor)

The Kotlin/JVM protocol module must not depend on the Android `:editor-core:editor-api`, Sora, Android framework or file-provider implementations. The following adapters belong to their owning integration modules:

| Target owner | Integration source | Responsibility |
|---|---|---|
| `:editor-core:editor-runtime` | `EditorDocumentChangeAdapter.kt` | bridge post-commit EditorDocument listener into CommittedTransactionInput |
| `:editor-core:editor-runtime` | `EditorSessionStateAdapter.kt` | project canonical EditorSession.stateFlow into instance-local Flow state |
| `:editor-core:editor-runtime` | existing `EditorEventHub.kt` evolution | preserve coarse legacy consumers while adding fine-grained stream |
| `:editor-core:editor-runtime` | `EditorInstanceRegistry.kt` integration | bind/detach instances and document scope lifecycle |
| file/workspace owner | `DocumentProviderEventAdapter.kt` | external provider rename/delete/change mapping |
| file/workspace owner | `FileWatcherEventAdapter.kt` | watcher lifecycle and external modification reconciliation |
| Android/Sora integration owner | Sora/IME callback adapter | platform callbacks without leaking Android types into protocol core |

These are integration targets, not files to create inside `:flow-event:flow-event-editor`. The existing module `adapter/` target directory is removed from the authoritative map.

Processor invariant: after a sequence/revision gap, failed projection or cancelled projection apply, the consumer stops accepting further deltas. Snapshot installation is accepted only for the same document and a non-older generation; within the same generation it must cover the maximum observed gap revision and sequence.

Recovery invariants: snapshot reads are bounded by caller-supplied byte budgets; leases are closed by the coordinator; acquisition/install is bounded by a monotonic coroutine timeout; stale generation/revision/sequence snapshots are rejected; a consumer resumes only after an installer reports the exact snapshot cursor and the processor accepts it.

Interaction/rendering semantics: cursor, selection, viewport and IME facts are ephemeral and editor-instance scoped; authoritative latest state remains EditorSession StateFlow. Cursor/selection/IME payloads are bounded. Render invalidations merge only when document, content revision and layout revision match; revision changes promote to full invalidation. RenderRevisionGate accepts only the latest owner/revision/layout/generation token.

Language/search/history/save/file semantics: asynchronous analysis results are revision- and request-gated; query text is excluded from search events; replace/format/undo/redo report committed transactions; save completion names the exact saved revision and dirty state is derived from current vs last-saved revision; physical saves are serialized; external file events contain identity/revision metadata but never file contents.

Generic topic adapters support document and EditorInstance scopes. Document changes use the document scope; cursor/selection/viewport/render events use the EditorInstance scope. All publishers retain Core admission/backpressure semantics and all subscribers return Core-managed SubscriptionHandle ownership.

Request lifecycle ownership: cancellable request Job/timeout/terminal-state registry remains in flow-event-runtime's existing PendingRequestRegistry. Editor contracts emit request IDs and revision-tagged outcomes; the Editor module does not create a second request registry.

Document stream guarantees: one bounded SharedFlow buffer per document (shared among collectors, not one queue per subscriber); byte budget is derived from batch byte ceiling × buffer capacity; SUSPEND and non-blocking tryPublish expose backpressure explicitly; no-subscriber publication advances the committed cursor and requires a fresh snapshot for a later subscriber; every consumer acknowledges only contiguous committed changes; resync rebases the active registration only when the snapshot exactly matches the current stream head.

Journal reliability boundary: the included InMemoryDocumentChangeJournal is bounded and volatile, not durable. JournalStorageAdapter defines the atomic durable-storage boundary but has no production backend yet. Dispatcher appends before live publication when a journal is configured; append failure advances the committed stream cursor without delivering the delta, marks all consumers snapshot-required, and permanently marks that dispatcher journal out-of-sync until it is replaced/recovered.
## 2026-12-15 cross-branch reconciliation and exact PR inventory

Main contains only the Editor module build.gradle.kts; there are no Editor src/main Kotlin files on main.
PR #639 on feat/flow-event-editor-production contains exactly 123 Kotlin production files in the current PR file listing. All are PRESENT_UNVERIFIED, not compile-verified or merged.
The separate feat/editor-renderer-flow-event-expansion flow-event tree contains DEVELOPMENT_PLAN.md, README.md, audit/, flow-event-android/ and flow-event-core/ only. It contains no flow-event-editor module or modules directory in the inspected tree.
PR #638 is already merged, but its changed files implement Runtime, Android and app bridges, not the Editor module.

### Exact source inventory (PRESENT_UNVERIFIED)

The 123-row `IMPLEMENTED_SOURCE_UNVERIFIED` ledger above is the canonical inventory. It is cross-checked against the current PR #639 changed paths; no second hand-copied file list is maintained, preventing stale duplicate inventories.

### Remaining implementation responsibilities (not present in the PR inventory)

- Sora/DocumentProvider/FileWatcher producer adapters and authoritative DocumentTransaction bridge.
- Runtime-integrated Document/EditorInstance scope registries, owner lifecycle and deterministic teardown.
- EditorSession-backed Document/EditorInstance state projections and lifecycle integration; do not duplicate the editor-api authoritative state store.
- Durable Journal adapter backed by the Storage owner; current InMemory Journal is not durable.
- Wire the external-change reconciler and save-conflict bridge into real editor-api, DocumentProvider and FileWatcher producers/consumers.
- Renderer integration consuming visible range plus bounded overscan; current rendering contracts do not prove renderer integration.
- Parser/LSP service integration and cancellation propagation.
- Exact-head compile/integration verification and measured performance evidence.

### Gate

Do not begin Editor test-source planning or implementation until the full production source map and plan have been implemented and reconciled. Cancelled Actions runs are not passing verification.

Replay integration: journal replay requires the live stream collector to be paused/cancelled. Each entry is integrity-checked and applied through the same DocumentChangeProcessor continuity gate. Replay completes only when the processor cursor exactly matches the current stream head; otherwise the caller continues paging, waits for stream commit, or performs snapshot resync. A fresh stream registration is created after replay.


Adapter boundaries: EditorEventAdapter consumes only authoritative committed-transaction records; it never mutates Document state. EditorStreamHandle owns one collector and only acknowledges applied contiguous changes. ExternalChangeReconciler delegates the atomic reload/merge to the editor-api applier. UndoRedoCommitBridge requires an explicit UNDO/REDO direction. DocumentSaveEventBridge publishes SaveStarted only after the serialized save coordinator acquires its write slot. Document metadata revision is independent from text content revision.

Stream gap monitoring: EditorStreamHandle merges the ordered change stream with the stream StateFlow. This makes no-subscriber/backpressure/journal-failure cursor advances observable even when no subsequent delta is emitted. Recovery callback runs serially with change application; after a successful snapshot it verifies processor and registration cursors match, and the stream filters buffered deltas already covered by that snapshot.


State ownership: no parallel Editor state store is created in flow-event-editor. Document text, cursor/selection/viewport and save state remain authoritative in editor-api/EditorSession; this module provides event contracts and adapters. Runtime owns cross-document/EditorInstance scope registries and subscription-owner lifecycle. The committed `CommittedTransactionInput` is the editor-api transaction boundary record; no duplicate `DocumentTransactionRecord` model is planned.


Stream generation replacement: DocumentStreamRegistry.replace requires a strictly newer StreamGeneration and a runtime-owned retirement callback. The callback must cancel old EditorStreamHandle/subscription jobs before the old stream is closed and replaced. A new producer lifetime is never reopened in place.


Journal cursor recovery: DocumentChangeJournal.cursorAt resolves the consumer's last applied (DocumentRevision, DocumentSequence) to a retained JournalCursor. JournalReplayCoordinator can therefore start from the processor state without requiring consumers to persist a second cursor. If the applied position has expired from retention, the coordinator requests a snapshot.


External payload boundary: every ChangePayloadReference carries a SHA-256 content digest. JournalIntegrity binds that digest into the event record; the consumer's ChangePayloadStore lease must verify the complete referenced bytes before the projection applier commits. Journal record byte quotas do not include external payload storage quotas; payload retention is owned by the payload store/storage adapter.


Stream memory bounds: the buffer configuration separately caps inline UTF-8 payload bytes and aggregate edit/range descriptor counts. Capability declarations validate the product of batch capacity × per-batch limits; external payload bytes remain outside the event buffer and are accessed through leases.


Document lifecycle and state projection: low-frequency document lifecycle facts have a dedicated typed topic and document-scoped Flow adapter. Cursor, selection and viewport latest-state projections are read from EditorSession StateFlows and published under EditorInstance scope; this module creates no second state store. The state projection uses a supervised owner-bound collector group and bounded StateFlow conflation.


## Android integration boundary update — 2026-12-15

Android lifecycle and callback adapters are separately inventoried in `EDITOR_ANDROID_INTEGRATION_SOURCE_MAP.md`; they are not counted in the 129-entry Kotlin/JVM Editor implementation ledger (the full Git Tree contains 140 Kotlin blobs; see the exact inventory document). The Android module now exposes `:flow-event:flow-event-editor` and includes bounded committed-callback ingestion, lifecycle-owned transaction ingestion and lifecycle-gated EditorSession projection adapters.

Raw Sora ContentListener callbacks are not authoritative committed transaction records: they do not supply protocol transaction/revision/sequence/generation identity. Concrete editor-api transaction owner wiring remains not implemented. Android adapter sources are committed but unverified; no Editor tests or test planning were added.


## Reconciliation required after PR #640 merge — 2026-12-15

- PR #640 merged to `main` at `b167544a4b1ad455c397de64dcc17a0f67358f3f`; source files previously labeled TARGET/PENDING in historical planning snapshots may now be present.
- Main audit base: `d40762ae98356eecf7f81cf79d2f54a6780157fb`.
- This document's TARGET inventory is not yet a verified current file inventory. Before subsequent implementation, compare each target against the Git tree, mark `PRESENT_UNVERIFIED`, `VERIFIED`, `MISSING`, `DUPLICATE`, or `OWNER_EXTERNAL`, and correct repeated names (including `DocumentMetadataRevision`) and mismatched ownership.
- Production integration gaps remain distinct from protocol model presence: authoritative editor-api commit source, EditorSession/EditorInstance owner lifecycle, Sora bridge, DocumentProvider/FileWatcher external-change coordination, durable Journal storage, and real renderer/LSP consumer hookup require evidence of implementation.
- Test source remains gated behind completion and review of the production map and plan. Merge status alone is not a test or build pass.


## Exact mainline Git Tree reconciliation — 2026-12-15

- Main/base SHA: `d40762ae98356eecf7f81cf79d2f54a6780157fb`.
- Editor Kotlin subtree SHA: `051479ed5a98e23a811332370ab1d11595ed7c70`.
- Git Trees API: `truncated=false`; actual Kotlin source blobs: **140**.
- Existing `IMPLEMENTED_SOURCE_UNVERIFIED` ledger rows: **128**. All 128 ledger paths are present in the exact tree.
- The main baseline had **12 additional paths** outside the 128-row ledger. PR #644 removes those superseded paths after source inspection/reference search; the current PR head therefore has 128 production source files matching the ledger.

### Twelve superseded mainline paths removed by PR #644

| Status | File | Disposition / canonical replacement |
|---|---|---|
| REMOVED_IN_PR644 | api/DocumentEventPublisher.kt | no production call sites; generic EditorEventPublisher/EditorChangePublisher retained |
| REMOVED_IN_PR644 | api/DocumentEventSubscriber.kt | no production call sites; generic EditorEventSubscriber/EditorChangeSubscriber retained |
| REMOVED_IN_PR644 | change/DocumentChangeBatch.kt | old standalone implementation only used by removed change/DocumentChangeProcessor; model/DocumentChangeBatch retained |
| REMOVED_IN_PR644 | change/DocumentChangeProcessor.kt | self-contained obsolete processor; processor/DocumentChangeProcessor retained by stream/recovery/journal |
| REMOVED_IN_PR644 | change/DocumentChangeSequencer.kt | no production call sites; identity/DocumentSequence remains the protocol identity |
| REMOVED_IN_PR644 | change/DocumentVersionValidator.kt | only referenced by removed legacy processor; processor continuity gate retained |
| REMOVED_IN_PR644 | journal/JournalModels.kt | redeclares JournalCursor, JournalEntry and JournalRetentionPolicy |
| REMOVED_IN_PR644 | model/DocumentTransaction.kt | no production call sites; editor-api EditTransaction plus CommittedTransactionInput remain authoritative |
| REMOVED_IN_PR644 | model/DocumentVersion.kt | duplicate value classes; identity package retained |
| REMOVED_IN_PR644 | model/TextEdit.kt | conflicting UTF-16 Int range model; editor-api UTF-8 byte offsets backed by Long retained |
| REMOVED_IN_PR644 | state/EditorInstanceState.kt | duplicate state DTO; EditorSession remains authoritative |
| REMOVED_IN_PR644 | state/EditorStateStore.kt | second StateFlow store conflicts with EditorSession; read-only projection retained |

### Duplicate declarations in the historical target tree

The target-tree block above is a planning artifact and must not be used as the exact source inventory. Repeated names (including DocumentMetadataRevision, UndoRedoCommitBridge and DocumentSaveEventBridge) were corrected below; names not present in the module tree (EditorInstanceScope, EditorInstanceRegistry, DocumentScopeRegistry and EditorSubscriptionOwner) are not production files. The 140-blob inventory is authoritative for module paths; runtime-owned scope registries remain integration responsibilities unless a concrete implementation is added to the correct owner module.

### Canonical ownership and migration gate

- Document mutation, canonical UTF-8 byte offsets, EditTransaction, commit result, snapshot and EditorSession state remain owned by `:editor-core:editor-api`.
- The Editor Flow module owns protocol identity, committed event representation, bounded ordered streams, continuity, resync coordination and journal contracts; it does not own a second document store or EditorSession state store.
- Current stream/recovery/journal call sites consume `model/DocumentChangeBatch` and `processor/DocumentChangeProcessor`; the superseded same-named `change/*` implementations were removed in PR #644 after confirming no external production call sites.
- The inventory proves path/blob presence only. It does not prove correctness, compilation, integration or test success.
- No test source or test plan may be added before every production file has a canonical/legacy/external disposition and all production integration responsibilities are implemented.


### PR #644 exact-head source map status

The PR branch removed the twelve superseded files listed above. The 2026-12-15 post-cleanup checkpoint had 128 Kotlin production files. The current PR head adds `identity/DocumentConsumerId.kt` and `journal/ChangePayloadRetention.kt`; the exact current tree therefore contains **130 Kotlin production files**, matching the 130 `IMPLEMENTED_SOURCE_UNVERIFIED` ledger entries. The original 140-file mainline inventory remains as historical baseline evidence; do not count the 12 removed files as current PR-head sources. No Editor test files exist or were added.



## Authoritative editor-api producer integration update — 2026-12-15

| External source | Responsibility | Status |
|---|---|---|
| `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/document/CommittedDocumentTransaction.kt` | Immutable post-commit record; base-revision edit coordinates, post-commit ranges, origin and correlation metadata | IMPLEMENTED_UNVERIFIED |
| `editor-core/editor-api/src/main/kotlin/com/zerostudio/idea/editor/api/document/EditorDocument.kt` | Listener registration contract and optional EditTransaction correlation metadata | UPDATED_UNVERIFIED |
| `editor-core/document-engine/src/main/kotlin/com/zerostudio/idea/editor/document/storage/PieceTreeEditorDocument.kt` | Publishes records after apply and history navigation; maps ranges into post-commit coordinates | IMPLEMENTED_UNVERIFIED |

The producer boundary now exists at the authoritative document owner. It is not yet a Flow Event producer: the editor-runtime bridge must map Editor API identities/versions/origins into Contracts and Editor protocol types, assign a document stream generation, preserve callback order, and make bounded callback overflow trigger explicit stream recovery. Undo/redo use full-replacement records and require snapshot resynchronization. Do not treat the old compact `EditResult` listener as a complete transaction source.


## Editor Runtime committed transaction bridge — 2026-12-15

| External source | Responsibility | Status |
|---|---|---|
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentCommittedTransactionSource.kt` | Bounded listener-to-Flow source; API identity/version/origin/range mapping; full-replacement fallback on payload limits; explicit overflow | IMPLEMENTED_UNVERIFIED |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentFlowEventBinding.kt` | Owns EditorEventAdapter, callback teardown, graceful queue drain and failure propagation | IMPLEMENTED_UNVERIFIED |
| `editor-core/editor-runtime/build.gradle.kts` | Public dependency on flow-event-editor | UPDATED_UNVERIFIED |

Producer path: `EditTransaction → PieceTreeEditorDocument → CommittedDocumentTransaction → EditorDocumentCommittedTransactionSource → EditorEventAdapter → DocumentChangeDispatcher`.

The source registers before sampling initial revision and filters records already included in that initial cursor. Callback admission is bounded and overflow is explicit. The stream owner must supply a new StreamGeneration for each producer lifetime. Full-replacement records (undo/redo and payload/descriptor budget overflow) require a snapshot provider and resync coordinator; those are not yet wired. The map therefore marks the producer bridge implemented but does not mark end-to-end recovery or consumer integration complete.


| External source | Responsibility | Status |
|---|---|---|
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/DocumentStreamGenerationAllocator.kt` | Process-wide monotonic producer generation allocator; replacement generation must exceed the active stream generation | IMPLEMENTED_UNVERIFIED |

The allocator avoids a per-document map that would grow for every document ever opened. Its default sequence is process-local; durable journal deployments must restore the high-water mark before stream replacement after process restart.


### Full-replacement consumer guard — 2026-12-15

`processor/DocumentChangeProcessor.kt` now treats `DocumentChange.isFullReplacement` as a mandatory snapshot transition even when the revision/sequence chain is otherwise contiguous. It records the minimum recovery cursor, moves the consumer to GAP_DETECTED and returns PROJECTION_REQUIRES_SNAPSHOT without invoking the projection applier or advancing the consumer cursor. This prevents an empty full-replacement marker from being misapplied as a successful no-op edit.


## Runtime-owned external source map — 2026-12-15 (PR #644)

The following production files are owned by `:editor-core:editor-runtime`, outside the 129-file `:flow-event:flow-event-editor` Kotlin inventory by design:

| Status | Path | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentJournalFactory.kt` | Injects a per-generation Journal without claiming durability. |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentStreamRuntimeConfig.kt` | Bounds callback admission and stream resources. |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentStreamSession.kt` | Owns idempotent producer and Journal teardown. |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentStreamRuntime.kt` | Owns open/replace/close/closeAll and stream registry orchestration. |

These Runtime integration files do not change the Editor module Git Tree count. No test source is listed or added. Compile and integration verification remain pending.



## Consumer identity and resync compile correction — 2026-12-15

| Status | Path | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | `identity/DocumentConsumerId.kt` | Stable identity for an active document-stream consumer registration. |

Updated `stream/DocumentChangeStream.kt` and `stream/DocumentConsumerRegistration.kt` to use `DocumentConsumerId`; the nonexistent shared Contracts `SubscriptionId` dependency was removed. `recovery/DocumentResyncCoordinator.kt` now has an explicit result return after bounded timeout/recovery handling. Compilation is not yet verified.


## Exact PR #644 inventory refresh — 2026-12-15

- Previous reconciled subtree: `bbac90587e458ec63083d8be8715e3eae9c7f306` (129 blobs, `truncated=false`).
- Current exact subtree: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).
- Current implementation ledger: **130** rows, including `identity/DocumentConsumerId.kt` and `journal/ChangePayloadRetention.kt`.
- Main baseline remains 140 Kotlin blobs; the 12 superseded paths remain removed. The two additional PR-head-only files provide Editor consumer identity and journal payload-retention ownership.

All 130 files remain `IMPLEMENTED_SOURCE_UNVERIFIED`; this count is path reconciliation only, not compilation or integration evidence.





## Runtime teardown hardening — 2026-12-15

Updated external Runtime source `editor-core/editor-runtime/.../EditorDocumentStreamRuntime.kt`: closeAll now performs deterministic non-cancellable cleanup across all sessions, reports per-document failure without abandoning later documents, and individual close guarantees registry/session removal after attempting producer, stream and Journal teardown. Source remains IMPLEMENTED_SOURCE_UNVERIFIED.


## Exact-head compile compatibility correction — 2026-12-15

The exact PR #644 workflow run **49445241008** (head `97792ceb9fc6e23f63b9d249075704e2a2e77479`) reached Kotlin compilation and failed because an existing `DefaultEditorFacadeTest.FakeDocument` implementation does not implement the newly added `EditorDocument.addCommittedTransactionListener` member. No test source was modified. The Editor API now supplies an explicit default implementation that throws `UnsupportedOperationException` for document owners that have not implemented committed-transaction notifications; production owners that support the Flow Event bridge must override it. This preserves source compatibility without silently returning a no-op subscription or claiming notification support. Re-run exact-head production verification before marking this correction complete. This is a compile-compatibility repair only; it does not open the Editor test-source gate.


## Runtime-owned snapshot source map — 2026-12-15 (PR #644)

| Status | Path | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentSnapshotProvider.kt` | Binds snapshot acquisition to one document and StreamGeneration; rejects stale/foreign recovery requests and uses the producer's version-to-sequence mapping. |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentSnapshotLease.kt` | Owns one immutable Editor API snapshot and adapts bounded UTF-8 byte reads to the Editor Flow lease contract. |
| UPDATED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentStreamSession.kt` | Exposes the session snapshot provider and retires it when producer shutdown begins. |
| UPDATED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/EditorDocumentStreamRuntime.kt` | Constructs a generation-bound provider as part of producer preparation and transfers it to the session. |

The Editor protocol module's 129-file inventory is unchanged; these are external Runtime owner files. Snapshot provider/lease implementation is source-present but not yet exact-head compile-verified. Projection installer, cursor rebaser wiring and live consumer recovery remain open. No test source or test plan was added.


## External Runtime consumer integration ledger

These files are intentionally outside the 129-file Kotlin/JVM Editor protocol inventory. Their presence does not change the protocol-tree count.

| Status | Runtime source | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/.../EditorDocumentConsumerRuntimeConfig.kt` | Explicit replay, snapshot retry and timeout bounds |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/.../EditorDocumentConsumerSession.kt` | Consumer processor/registration/Job ownership surface |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/.../EditorDocumentConsumerRecovery.kt` | Journal-first replay, snapshot fallback, live-head gate and cursor rebase |
| IMPLEMENTED_SOURCE_UNVERIFIED | `editor-core/editor-runtime/.../EditorDocumentConsumerRuntime.kt` | Consumer attach, exact initial-cursor validation and deterministic teardown |
| UPDATED_UNVERIFIED | `editor-core/editor-runtime/.../EditorDocumentStreamSession.kt` | Internal Journal access for Runtime recovery; producer remains close owner |

The runtime requires caller-supplied atomic projection apply/install implementations. Renderer, parser/LSP, search/index, save/history and file-provider adapters are not represented as complete by this generic owner. Durable Journal storage and payload retention remain DEFERRED. No Editor test source or test plan was added; compile and integration are unverified.


## Stream registration handoff hardening — 2026-12-15

The existing protocol files `stream/DocumentConsumerRegistration.kt`, `stream/DocumentStreamState.kt` and `stream/DocumentChangeStream.kt` now implement a reserved-registration state:

- A registration is inserted before the collector attaches.
- Pending and attached consumer counts are distinct.
- A commit observed while any registration is pending advances the stream head and sets an explicit snapshot-required state instead of relying on SharedFlow replay that does not exist.
- A stale pending cursor may attach only after that gap is recorded; recovery must rebase it to the current head.
- Pending registrations are explicitly released on cancellation-before-start, and stream DRAIN accounts for pending registrations.

These are updates to existing production paths; the Editor protocol tree remains 129 files. Durable Journal/payload retention and concrete projection adapters remain DEFERRED. No Editor test source or test plan was added; compile and integration remain unverified.


## Journal/payload lifecycle audit — 2026-12-15

- `JournalStorageAdapter`: SPI only; no concrete crash-consistent backend evidenced in the active source tree.
- `InMemoryDocumentChangeJournal`: VOLATILE; currently stores references without pinning payload owner resources.
- `ChangePayloadStore`/`ChangePayloadLease`: bounded-read and SHA-256 integrity contract exists; resource retention/pinning integration remains open.
- Remaining production targets: Storage-owned durable adapter, payload quota + pin lifecycle, renderer/LSP/search/save projections, Sora/DocumentProvider/FileWatcher producer integrations.
- Gate: no Editor test-source planning or implementation until all production source-map entries are implemented or explicitly removed with rationale and reviewed.


## Source-map status addendum — D-Journal planned, 2026-12-15

| Area | Status | Notes |
|---|---|---|
| Journal SPI | Implemented | Cursor/replay/checkpoint/retention contract exists |
| In-memory journal | Implemented | Explicit VOLATILE durability; process-local only |
| Durable record codec | Not implemented | Versioned bounded record format required |
| Segment/manifest store | Not implemented | Crash-consistent atomic publication required |
| Recovery scanner | Not implemented | Tail/corruption/schema handling required |
| Durable journal implementation | Not implemented | Must implement existing SPI, no duplicate API |
| Payload retention lease | Partially implemented | Editor journal exposes an optional retain/release contract and the volatile journal owns pins across retention; storage-owner implementation remains open |
| Runtime durable factory | Not implemented | Must preserve generation high-water mark |
| Concrete projection snapshot installers | Not implemented | Required for full-replacement and overflow recovery |
| Renderer/parser/search/save/file consumers | Not implemented | Concrete callers and adapters required |
| Editor test planning | Blocked | E9 production source-map closure is not complete |

This addendum is planning/status synchronization only; it does not claim that durable storage code has been written or verified.


## Payload retention lifecycle implementation — 2026-12-15

| Area | Status | Notes |
|---|---|---|
| Payload retention SPI | Implemented, source-unverified | journal/ChangePayloadRetention.kt; a successful retain returns a closeable pin for the exact reference |
| In-memory journal payload pins | Implemented, source-unverified | Optional retention store; pins acquired before batch acceptance and released on eviction/close |
| Append rejection | Updated, source-unverified | PAYLOAD_UNAVAILABLE distinguishes a missing immutable payload from ordinary journal capacity rejection |
| Storage-owned payload provider | Not implemented | Must be tied to the actual payload storage owner |
| Durable journal / recovery scanner | Not implemented | Still blocked on codec, atomic segment publication and recovery semantics |
| Editor tests | Blocked | No test source or test plan added; E9 remains open |


## Exact PR #644 Journal payload-retention source update — 2026-12-15

- Exact PR HEAD: `b371bda79e198fc1798c60d7ab228e6df8fe09d3`.
- Exact Editor subtree: `f4726150247afd7b59526a6ca55813ae0924c369`; Git Trees API `truncated=false`; **130 Kotlin production files**.
- Added `journal/ChangePayloadRetention.kt`; updated `JournalAppendResult.kt` and `InMemoryDocumentChangeJournal.kt` to optionally acquire immutable payload pins before batch admission, roll back on rejection/cancellation, and release pins on retention eviction or journal close.
- The in-memory implementation remains `VOLATILE`. No concrete payload-store owner or durable journal backend is claimed.
- No Editor test source or test plan was added; E9/E10 gates remain unchanged.


### Dispatcher consistency follow-up — 2026-12-15

`DocumentChangeDispatcher` now treats `PAYLOAD_UNAVAILABLE` as a committed-but-unjournaled failure: it records the batch as not delivered and marks the journal out of sync. The batch is not published live after the journal rejects it, preventing the stream from advancing beyond a journal that cannot replay the transaction. The exact Editor subtree remains 130 Kotlin production files; updated subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369`.


### Closed-journal replay guard — 2026-12-15

`InMemoryDocumentChangeJournal.close()` releases payload pins; therefore replay and cursor lookup now reject/return null after closure. `JournalReplayResult.JournalClosed` is mapped by `JournalReplayCoordinator` to the explicit `JOURNAL_CLOSED` snapshot-recovery reason. This prevents a closed journal from returning records whose external payload pins have already been released. Current Editor tree: 130 Kotlin production files; subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`.


### Cursor metadata after close — clarification

The journal may still resolve a cursor from its retained in-memory metadata after close; this does not authorize replay. `replayAfter` is the authoritative closed-state gate and returns `JournalReplayResult.JournalClosed`, while checkpoint lookup returns null. This lets the replay coordinator distinguish a closed journal from an expired cursor and fall back to snapshot recovery without exposing unpinned payload entries. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).
