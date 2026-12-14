# Editor Flow Event Production Source Map and Status

Baseline: 2026-12-15. Target package: com.zerostudio.idea.flow.event.editor. This is a target map, not a claim that files exist. No test source is listed.

Legend: EXISTING = inspected repository source; INTEGRATION = owned by another module; TARGET = production file pending; DEFERRED = requires a real external owner.

## Existing external owners

- EXISTING: flow-event-core Event, EventTopic, Publisher, Subscriber, Envelope, Metadata, Scope, SubscriptionHandle.
- EXISTING: flow-event-contracts common Identifiers.kt.
- INTEGRATION: editor-core/editor-api EditorTypes.kt (editor-api IDs/version/UTF-8 byte ranges).
- INTEGRATION: editor-core/editor-api EditorDocument.kt (snapshots, transactions, commits, save/history).
- INTEGRATION: editor-core/editor-api EditorSession.kt (canonical state StateFlow).
- INTEGRATION: editor-core/editor-runtime EditorDomainEvent.kt / EditorEventBus.kt / EditorEventHub.kt (coarse event facade).
- INTEGRATION: flow-event-runtime Hub/Domain/scope owners.
- DEFERRED: durable Storage journal adapter; Android/Sora callback adapter.

## Target production tree

```text
flow-event-editor/src/main/kotlin/com/zerostudio/idea/flow/event/editor/
├── api/ EditorEventPublisher.kt, EditorEventSubscriber.kt, EditorProtocolCapabilities.kt,
│        EditorEventAdapter.kt, EditorChangePublisher.kt,
│        EditorChangeSubscriber.kt, EditorEventTopics.kt,
│        EditorInteractionTopics.kt, EditorRenderTopics.kt, EditorLanguageTopics.kt,
│        EditorIntelligenceTopics.kt, EditorStructureTopics.kt,
│        EditorSearchTopics.kt, EditorHistoryTopics.kt, EditorPersistenceTopics.kt,
│        EditorFormattingTopics.kt, EditorFileTopics.kt,
│        EditorProtocolCapabilities.kt, EditorStreamHandle.kt, EditorEventAdapter.kt
├── identity/ DocumentRevision.kt, DocumentSequence.kt, StreamGeneration.kt,
│             EditorViewRevision.kt, LanguageConfigRevision.kt, DocumentMetadataRevision.kt,
│             TransactionId.kt, EditorProtocolIdentityMapper.kt
├── model/ DocumentChange.kt, DocumentChangeBatch.kt, EditorPayloadLimits.kt,
│          Utf8ByteLength.kt, TransactionPayloadBudget.kt, DocumentSnapshotDescriptor.kt,
│          DocumentTransactionRecord.kt, TextEditDescriptor.kt, TextByteRange.kt,
│          ChangePayloadReference.kt, DocumentMetadataRevision.kt, CommitOrigin.kt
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
├── processor/ DocumentChangeProcessor.kt, ChangeApplyResult.kt, DocumentRecoveryRequirement.kt,
│              ChangeContinuityValidator.kt, DuplicateChangeGuard.kt,
│              RevisionGapDetector.kt, ConsumerRevisionState.kt
├── recovery/ DocumentSnapshotProvider.kt, DocumentSnapshotLease.kt, DocumentSnapshotInstaller.kt,
│             DocumentResyncRequest.kt, DocumentResyncSession.kt,
│             DocumentResyncCoordinator.kt, DocumentConsumerCursorRebaser.kt, ExternalChangeReconciler.kt,
│             SnapshotRevisionValidator.kt, ResyncResult.kt, ExternalChangeReconciler.kt
├── state/ DocumentLifecycleState.kt, DocumentDirtyState.kt, DocumentSaveState.kt,
│          EditorInstanceState.kt, EditorInstanceStateBridge.kt, EditorCursorState.kt,
│          EditorSelectionState.kt, EditorViewportState.kt
├── interaction/ EditorInteractionEvents.kt, EditorInputCompositionEvents.kt,
│               EditorCursorEvents.kt, EditorSelectionEvents.kt, EditorViewportEvents.kt
├── rendering/ EditorLayoutEvents.kt, EditorRenderEvents.kt, LayoutRevision.kt, RenderGeneration.kt,
│             RenderRevisionGate.kt, RenderInvalidationCoalescer.kt,
│             VisibleRangeSubscription.kt
├── language/ EditorLanguageEvents.kt, LexerParserEvents.kt, SyntaxHighlightEvents.kt,
│             SemanticTokenEvents.kt, DiagnosticEvents.kt, AnalysisRevisionGate.kt
├── intelligence/ EditorIntelligenceEvents.kt, CompletionEvents.kt,
│                HoverNavigationEvents.kt, CodeActionEvents.kt
├── search/ EditorSearchEvents.kt, EditorReplaceEvents.kt, EditorIndexInvalidation.kt
├── file/ EditorFileEvents.kt
├── formatting/ EditorFormattingEvents.kt
├── history/ EditorHistoryEvents.kt, HistoryRevisionMapper.kt, UndoRedoCommitBridge.kt
├── save/ EditorSaveEvents.kt, SaveRevisionTracker.kt, DocumentSaveCoordinator.kt,
│         DocumentSaveEventBridge.kt
├── lifecycle/ DocumentEventScope.kt, EditorInstanceEventScope.kt, EditorInstanceScope.kt, EditorInstanceRegistry.kt,
│              DocumentScopeRegistry.kt, EditorSubscriptionOwner.kt

```

## Implementation ledger

### Implemented production files

| Status | File | Responsibility |
|---|---|---|
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentRevision.kt | monotonic committed content revision |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/DocumentSequence.kt | per-document stream sequence |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/StreamGeneration.kt | producer lifetime generation |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/TransactionId.kt | transaction identity |
| IMPLEMENTED_SOURCE_UNVERIFIED | identity/EditorProtocolIdentityMapper.kt | Contracts identity bridge without Android dependency |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TextByteRange.kt | canonical UTF-8 byte range |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/ChangePayloadReference.kt | immutable large payload reference |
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
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamConfig.kt | bounded count/byte buffer configuration |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamState.kt | stream lifecycle, cursor and backpressure state |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentConsumerCursor.kt | per-collector applied cursor |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentConsumerRegistration.kt | stream-owned consumer registration |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamClosePolicy.kt | drain/immediate shutdown policy |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentChangeStream.kt | bounded shared per-document delta Flow |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentChangeDispatcher.kt | explicit publish/tryPublish admission facade |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamRegistry.kt | document stream lifecycle registry |
| IMPLEMENTED_SOURCE_UNVERIFIED | recovery/DocumentConsumerCursorRebaser.kt | recovery-to-stream cursor bridge contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | stream/DocumentStreamConsumerCursorRebaser.kt | snapshot cursor rebase adapter |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalCursor.kt | independent journal replay cursor |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalIntegrity.kt | SHA-256 event metadata/inline payload digest |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalEntry.kt | immutable journal record |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalRetentionPolicy.kt | bounded entry/byte retention |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalAppendResult.kt | explicit append admission/rejection |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalReplayPage.kt | bounded cursor replay result/page |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalCheckpoint.kt | snapshot/journal checkpoint contract |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/DocumentChangeJournal.kt | cursor-addressable journal SPI |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/InMemoryDocumentChangeJournal.kt | bounded volatile journal implementation |
| IMPLEMENTED_SOURCE_UNVERIFIED | journal/JournalStorageAdapter.kt | crash-consistent durable storage SPI |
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
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionInput.kt | immutable committed callback boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionMapper.kt | maps validated commit input to event |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionRecordValidator.kt | revision/identity/range/budget validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionOrdering.kt | deterministic base/post-commit range order |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TransactionPayloadBudget.kt | aggregate inline payload accounting |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/DocumentChangeBatch.kt | bounded ordered batch preserving transaction boundaries |



Implemented production sources (122 files). Every row marked IMPLEMENTED_SOURCE_UNVERIFIED is committed, but has not been compile-verified. Remaining files in the target tree are TARGET. External owners remain EXISTING/INTEGRATION/DEFERRED. A target becomes implemented only when the exact production file is committed and its API has a defined producer/consumer. Interfaces without real callers are not complete. No placeholder/no-op/demo source is accepted. Tests remain outside this map until the production source-map closure gate.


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
PR #639 on feat/flow-event-editor-production contains exactly 122 Kotlin production files in the current PR file listing. All are PRESENT_UNVERIFIED, not compile-verified or merged.
The separate feat/editor-renderer-flow-event-expansion flow-event tree contains DEVELOPMENT_PLAN.md, README.md, audit/, flow-event-android/ and flow-event-core/ only. It contains no flow-event-editor module or modules directory in the inspected tree.
PR #638 is already merged, but its changed files implement Runtime, Android and app bridges, not the Editor module.

### PR #639 exact source list (PRESENT_UNVERIFIED)

#### api/
- api/EditorChangePublisher.kt — PRESENT_UNVERIFIED
- api/EditorChangeSubscriber.kt — PRESENT_UNVERIFIED
- api/EditorEventPublisher.kt — PRESENT_UNVERIFIED
- api/EditorEventSubscriber.kt — PRESENT_UNVERIFIED
- api/EditorEventTopics.kt — PRESENT_UNVERIFIED
- api/EditorFileTopics.kt — PRESENT_UNVERIFIED
- api/EditorFormattingTopics.kt — PRESENT_UNVERIFIED
- api/EditorHistoryTopics.kt — PRESENT_UNVERIFIED
- api/EditorIntelligenceTopics.kt — PRESENT_UNVERIFIED
- api/EditorInteractionTopics.kt — PRESENT_UNVERIFIED
- api/EditorLanguageTopics.kt — PRESENT_UNVERIFIED
- api/EditorPersistenceTopics.kt — PRESENT_UNVERIFIED
- api/EditorRenderTopics.kt — PRESENT_UNVERIFIED
- api/EditorSearchTopics.kt — PRESENT_UNVERIFIED
- api/EditorStructureTopics.kt — PRESENT_UNVERIFIED
#### file/
- file/EditorFileEvents.kt — PRESENT_UNVERIFIED
#### formatting/
- formatting/EditorFormattingEvents.kt — PRESENT_UNVERIFIED
#### history/
- history/EditorHistoryEvents.kt — PRESENT_UNVERIFIED
- history/HistoryRevisionMapper.kt — PRESENT_UNVERIFIED
#### identity/
- identity/DocumentRevision.kt — PRESENT_UNVERIFIED
- identity/DocumentSequence.kt — PRESENT_UNVERIFIED
- identity/EditorProtocolIdentityMapper.kt — PRESENT_UNVERIFIED
- identity/EditorViewRevision.kt — PRESENT_UNVERIFIED
- identity/LanguageConfigRevision.kt — PRESENT_UNVERIFIED
- identity/StreamGeneration.kt — PRESENT_UNVERIFIED
- identity/TransactionId.kt — PRESENT_UNVERIFIED
#### intelligence/
- intelligence/CodeActionEvents.kt — PRESENT_UNVERIFIED
- intelligence/CompletionEvents.kt — PRESENT_UNVERIFIED
- intelligence/EditorIntelligenceEvents.kt — PRESENT_UNVERIFIED
- intelligence/HoverNavigationEvents.kt — PRESENT_UNVERIFIED
#### interaction/
- interaction/EditorCursorEvents.kt — PRESENT_UNVERIFIED
- interaction/EditorInputCompositionEvents.kt — PRESENT_UNVERIFIED
- interaction/EditorInteractionEvents.kt — PRESENT_UNVERIFIED
- interaction/EditorSelectionEvents.kt — PRESENT_UNVERIFIED
- interaction/EditorViewportEvents.kt — PRESENT_UNVERIFIED
#### journal/
- journal/DocumentChangeJournal.kt — PRESENT_UNVERIFIED
- journal/InMemoryDocumentChangeJournal.kt — PRESENT_UNVERIFIED
- journal/JournalAppendResult.kt — PRESENT_UNVERIFIED
- journal/JournalCheckpoint.kt — PRESENT_UNVERIFIED
- journal/JournalCursor.kt — PRESENT_UNVERIFIED
- journal/JournalEntry.kt — PRESENT_UNVERIFIED
- journal/JournalIntegrity.kt — PRESENT_UNVERIFIED
- journal/JournalReplayPage.kt — PRESENT_UNVERIFIED
- journal/JournalRetentionPolicy.kt — PRESENT_UNVERIFIED
- journal/JournalStorageAdapter.kt — PRESENT_UNVERIFIED
#### language/
- language/AnalysisRevisionGate.kt — PRESENT_UNVERIFIED
- language/DiagnosticEvents.kt — PRESENT_UNVERIFIED
- language/EditorLanguageEvents.kt — PRESENT_UNVERIFIED
- language/LexerParserEvents.kt — PRESENT_UNVERIFIED
- language/SemanticTokenEvents.kt — PRESENT_UNVERIFIED
- language/SyntaxHighlightEvents.kt — PRESENT_UNVERIFIED
#### lifecycle/
- lifecycle/DocumentEventScope.kt — PRESENT_UNVERIFIED
- lifecycle/EditorInstanceEventScope.kt — PRESENT_UNVERIFIED
#### model/
- model/ChangePayloadReference.kt — PRESENT_UNVERIFIED
- model/CommitOrigin.kt — PRESENT_UNVERIFIED
- model/DocumentChange.kt — PRESENT_UNVERIFIED
- model/DocumentChangeBatch.kt — PRESENT_UNVERIFIED
- model/DocumentSnapshotDescriptor.kt — PRESENT_UNVERIFIED
- model/EditorPayloadLimits.kt — PRESENT_UNVERIFIED
- model/TextByteRange.kt — PRESENT_UNVERIFIED
- model/TextEditDescriptor.kt — PRESENT_UNVERIFIED
- model/TransactionPayloadBudget.kt — PRESENT_UNVERIFIED
- model/Utf8ByteLength.kt — PRESENT_UNVERIFIED
#### processor/
- processor/ChangeApplyResult.kt — PRESENT_UNVERIFIED
- processor/ChangeContinuityValidator.kt — PRESENT_UNVERIFIED
- processor/ConsumerRevisionState.kt — PRESENT_UNVERIFIED
- processor/DocumentChangeApplier.kt — PRESENT_UNVERIFIED
- processor/DocumentChangeProcessor.kt — PRESENT_UNVERIFIED
- processor/DocumentRecoveryRequirement.kt — PRESENT_UNVERIFIED
- processor/DuplicateChangeGuard.kt — PRESENT_UNVERIFIED
- processor/RevisionGapDetector.kt — PRESENT_UNVERIFIED
#### recovery/
- recovery/DocumentConsumerCursorRebaser.kt — PRESENT_UNVERIFIED
- recovery/DocumentResyncCoordinator.kt — PRESENT_UNVERIFIED
- recovery/DocumentResyncRequest.kt — PRESENT_UNVERIFIED
- recovery/DocumentResyncSession.kt — PRESENT_UNVERIFIED
- recovery/DocumentSnapshotInstaller.kt — PRESENT_UNVERIFIED
- recovery/DocumentSnapshotLease.kt — PRESENT_UNVERIFIED
- recovery/DocumentSnapshotProvider.kt — PRESENT_UNVERIFIED
- recovery/ResyncResult.kt — PRESENT_UNVERIFIED
- recovery/SnapshotRevisionValidator.kt — PRESENT_UNVERIFIED
#### rendering/
- rendering/EditorLayoutEvents.kt — PRESENT_UNVERIFIED
- rendering/EditorRenderEvents.kt — PRESENT_UNVERIFIED
- rendering/EditorVisualEvent.kt — PRESENT_UNVERIFIED
- rendering/LayoutRevision.kt — PRESENT_UNVERIFIED
- rendering/RenderGeneration.kt — PRESENT_UNVERIFIED
- rendering/RenderInvalidationCoalescer.kt — PRESENT_UNVERIFIED
- rendering/RenderRevisionGate.kt — PRESENT_UNVERIFIED
- rendering/VisibleRangeSubscription.kt — PRESENT_UNVERIFIED
#### save/
- save/DocumentSaveCoordinator.kt — PRESENT_UNVERIFIED
- save/EditorSaveEvents.kt — PRESENT_UNVERIFIED
- save/SaveRevisionTracker.kt — PRESENT_UNVERIFIED
#### search/
- search/EditorIndexInvalidation.kt — PRESENT_UNVERIFIED
- search/EditorReplaceEvents.kt — PRESENT_UNVERIFIED
- search/EditorSearchEvents.kt — PRESENT_UNVERIFIED
#### stream/
- stream/DocumentChangeDispatcher.kt — PRESENT_UNVERIFIED
- stream/DocumentChangeStream.kt — PRESENT_UNVERIFIED
- stream/DocumentConsumerCursor.kt — PRESENT_UNVERIFIED
- stream/DocumentConsumerRegistration.kt — PRESENT_UNVERIFIED

### Remaining implementation responsibilities (not present in the PR inventory)

- Sora/DocumentProvider/FileWatcher producer adapters and authoritative DocumentTransaction bridge.
- Runtime-integrated Document/EditorInstance scope registries, owner lifecycle and deterministic teardown.
- Authoritative Document/EditorInstance state stores and lifecycle projections.
- Durable Journal adapter backed by the Storage owner; current InMemory Journal is not durable.
- Real editor-api producer/consumer wiring, external file reconciliation and save-conflict integration.
- Renderer integration consuming visible range plus bounded overscan; current rendering contracts do not prove renderer integration.
- Parser/LSP service integration and cancellation propagation.
- Exact-head compile/integration verification and measured performance evidence.

### Gate

Do not begin Editor test-source planning or implementation until the full production source map and plan have been implemented and reconciled. Cancelled Actions runs are not passing verification.

### Additional source files on PR #639 page 2 (PRESENT_UNVERIFIED)

- stream/DocumentStreamClosePolicy.kt — PRESENT_UNVERIFIED
- stream/DocumentStreamConfig.kt — PRESENT_UNVERIFIED
- stream/DocumentStreamConsumerCursorRebaser.kt — PRESENT_UNVERIFIED
- stream/DocumentStreamRegistry.kt — PRESENT_UNVERIFIED
- stream/DocumentStreamState.kt — PRESENT_UNVERIFIED
- structure/EditorFoldingEvents.kt — PRESENT_UNVERIFIED
- structure/EditorNavigationEvents.kt — PRESENT_UNVERIFIED
- structure/EditorStructureEvents.kt — PRESENT_UNVERIFIED
- structure/EditorSymbolEvents.kt — PRESENT_UNVERIFIED
- transaction/CommittedTransactionInput.kt — PRESENT_UNVERIFIED
- transaction/CommittedTransactionMapper.kt — PRESENT_UNVERIFIED
- transaction/TransactionOrdering.kt — PRESENT_UNVERIFIED
- transaction/TransactionRecordValidator.kt — PRESENT_UNVERIFIED


Replay integration: journal replay requires the live stream collector to be paused/cancelled. Each entry is integrity-checked and applied through the same DocumentChangeProcessor continuity gate. Replay completes only when the processor cursor exactly matches the current stream head; otherwise the caller continues paging, waits for stream commit, or performs snapshot resync. A fresh stream registration is created after replay.


Adapter boundaries: EditorEventAdapter consumes only authoritative committed-transaction records; it never mutates Document state. EditorStreamHandle owns one collector and only acknowledges applied contiguous changes. ExternalChangeReconciler delegates the atomic reload/merge to the editor-api applier. UndoRedoCommitBridge requires an explicit UNDO/REDO direction. DocumentSaveEventBridge publishes SaveStarted only after the serialized save coordinator acquires its write slot. Document metadata revision is independent from text content revision.

Stream gap monitoring: EditorStreamHandle merges the ordered change stream with the stream StateFlow. This makes no-subscriber/backpressure/journal-failure cursor advances observable even when no subsequent delta is emitted. Recovery callback runs serially with change application; after a successful snapshot it verifies processor and registration cursors match, and the stream filters buffered deltas already covered by that snapshot.
