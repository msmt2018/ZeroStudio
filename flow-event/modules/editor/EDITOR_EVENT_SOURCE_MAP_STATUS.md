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
├── model/ DocumentChange.kt, DocumentChangeBatch.kt, DocumentSnapshotDescriptor.kt,
│          DocumentTransactionRecord.kt, TextEditDescriptor.kt, TextByteRange.kt,
│          ChangePayloadReference.kt, DocumentMetadataRevision.kt, CommitOrigin.kt
├── transaction/ CommittedTransactionMapper.kt, TransactionRecordValidator.kt,
│               TransactionOrdering.kt, TransactionBatcher.kt, TransactionPayloadBudget.kt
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

All target groups above are TARGET at baseline. External owners remain EXISTING/INTEGRATION/DEFERRED. A target becomes implemented only when the exact production file is committed and its API has a defined producer/consumer. Interfaces without real callers are not complete. No placeholder/no-op/demo source is accepted. Tests remain outside this map until the production source-map closure gate.
