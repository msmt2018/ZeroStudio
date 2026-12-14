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
├── api/ EditorChangePublisher.kt, EditorChangeSubscriber.kt, EditorEventTopics.kt,
│        EditorProtocolCapabilities.kt, EditorStreamHandle.kt, EditorEventAdapter.kt
├── identity/ DocumentRevision.kt, DocumentSequence.kt, StreamGeneration.kt,
│             TransactionId.kt, EditorProtocolIdentityMapper.kt
├── model/ DocumentChange.kt, DocumentChangeBatch.kt, TransactionPayloadBudget.kt,
│          DocumentSnapshotDescriptor.kt,
│          DocumentTransactionRecord.kt, TextEditDescriptor.kt, TextByteRange.kt,
│          ChangePayloadReference.kt, DocumentMetadataRevision.kt, CommitOrigin.kt
├── transaction/ CommittedTransactionInput.kt, CommittedTransactionMapper.kt,
│               TransactionRecordValidator.kt, TransactionOrdering.kt,
│               TransactionBatcher.kt
├── stream/ DocumentChangeStream.kt, DocumentStreamConfig.kt, DocumentStreamState.kt,
│           DocumentStreamRegistry.kt, DocumentChangeDispatcher.kt,
│           DocumentConsumerCursor.kt, DocumentConsumerRegistration.kt,
│           DocumentStreamClosePolicy.kt
├── processor/ DocumentChangeProcessor.kt, ChangeApplyResult.kt,
│              ChangeContinuityValidator.kt, DuplicateChangeGuard.kt,
│              RevisionGapDetector.kt, ConsumerRevisionState.kt
├── recovery/ DocumentSnapshotProvider.kt, DocumentSnapshotLease.kt,
│             DocumentResyncRequest.kt, DocumentResyncSession.kt,
│             DocumentResyncCoordinator.kt, SnapshotRevisionValidator.kt,
│             ResyncResult.kt, ExternalChangeReconciler.kt
├── journal/ DocumentChangeJournal.kt, JournalAppendResult.kt, JournalEntry.kt,
│            JournalCursor.kt, JournalReplayPage.kt, JournalCheckpoint.kt,
│            JournalRetentionPolicy.kt, JournalIntegrity.kt,
│            InMemoryDocumentChangeJournal.kt, JournalStorageAdapter.kt
├── state/ DocumentLifecycleState.kt, DocumentDirtyState.kt, DocumentSaveState.kt,
│          EditorInstanceState.kt, EditorInstanceStateBridge.kt, EditorCursorState.kt,
│          EditorSelectionState.kt, EditorViewportState.kt
├── interaction/ EditorInteractionEvents.kt, EditorInputCompositionEvents.kt,
│               EditorCursorEvents.kt, EditorSelectionEvents.kt, EditorViewportEvents.kt
├── rendering/ EditorLayoutEvents.kt, EditorRenderEvents.kt, RenderGeneration.kt,
│             RenderRevisionGate.kt, RenderInvalidationCoalescer.kt,
│             VisibleRangeSubscription.kt
├── language/ EditorLanguageEvents.kt, LexerParserEvents.kt, SyntaxHighlightEvents.kt,
│             SemanticTokenEvents.kt, DiagnosticEvents.kt, AnalysisRevisionGate.kt
├── intelligence/ CompletionEvents.kt, HoverNavigationEvents.kt, CodeActionEvents.kt,
│                EditorRequestLifecycle.kt
├── search/ EditorSearchEvents.kt, EditorReplaceEvents.kt, EditorIndexInvalidation.kt
├── formatting/ EditorFormattingEvents.kt
├── history/ EditorHistoryEvents.kt, HistoryRevisionMapper.kt, UndoRedoCommitBridge.kt
├── save/ EditorSaveEvents.kt, SaveRevisionTracker.kt, DocumentSaveEventBridge.kt
├── lifecycle/ DocumentEventScope.kt, EditorInstanceScope.kt, EditorInstanceRegistry.kt,
│              DocumentScopeRegistry.kt, EditorSubscriptionOwner.kt
└── adapter/ EditorDocumentChangeAdapter.kt, EditorSessionStateAdapter.kt,
             ExistingEditorEventHubAdapter.kt, DocumentProviderEventAdapter.kt,
             FileWatcherEventAdapter.kt
```

## Implementation ledger

### E1 committed production files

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
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionInput.kt | immutable committed callback boundary |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/CommittedTransactionMapper.kt | maps validated commit input to event |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionRecordValidator.kt | revision/identity/range/budget validation |
| IMPLEMENTED_SOURCE_UNVERIFIED | transaction/TransactionOrdering.kt | deterministic base/post-commit range order |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/TransactionPayloadBudget.kt | aggregate inline payload accounting |
| IMPLEMENTED_SOURCE_UNVERIFIED | model/DocumentChangeBatch.kt | bounded ordered batch preserving transaction boundaries |



Implemented in E1 production batch (19 files): identity/DocumentRevision.kt, DocumentSequence.kt, StreamGeneration.kt, TransactionId.kt, EditorProtocolIdentityMapper.kt; model/TextByteRange.kt, ChangePayloadReference.kt, TextEditDescriptor.kt, CommitOrigin.kt, DocumentChange.kt; api/EditorEventTopics.kt. These are committed production sources, not yet compile-verified. Remaining target groups are TARGET. External owners remain EXISTING/INTEGRATION/DEFERRED. A target becomes implemented only when the exact production file is committed and its API has a defined producer/consumer. Interfaces without real callers are not complete. No placeholder/no-op/demo source is accepted. Tests remain outside this map until the production source-map closure gate.


Batch-bound refinement: DocumentChangeBatch now enforces aggregate limits of 256 committed transactions, 16,384 edit descriptors, 16,384 changed ranges and 256 KiB inline UTF-8 payload. Per-transaction limits remain independently enforced. These are explicit admission ceilings, not measured optimal capacities; production tuning remains a later benchmark decision.
