# Document I/O — Complete Production and Test Source File Map

Module: :editor-core:document-io  
Base package: com.zerostudio.idea.editor.document.io  
Design authority: [document-io-complete-design.md](document-io-complete-design.md)

## 1. Status semantics

- PRESENT: path exists on the implementation branch; not proof of compilation.
- TEST_PRESENT: test source exists; not proof that it passes.
- HOST_WIRE: host/editor runtime callback or registration is required.
- GAP: behavior is not fully implemented or not connected end-to-end.
- FUTURE: recommended extension; do not add before confirming the gap.
- BUILD, TEST, DEVICE and PERF require independent evidence.

Main remains a scaffold baseline. This map describes the implementation branch and separates follow-up work.

## 2. Production source map — existing files

### 2.1 Root lifecycle

| File | Status | Responsibility |
|---|---|---|
| DocumentIoLifecycleController.kt | PRESENT / HOST_WIRE | Compose open, save, Save As, reload and external-change services behind editor-api lifecycle contract. Host supplies atomic reload and recovery wiring. |

### 2.2 api — provider and stream contracts [P0]

| File | Status | Responsibility |
|---|---|---|
| api/DocumentProvider.kt | PRESENT | Provider identity, source matching, capabilities, metadata, input and output. |
| api/DocumentProviderCapabilities.kt | PRESENT | Tri-state capabilities and atomic-replace helpers. |
| api/DocumentInputHandle.kt | PRESENT | InputStream ownership, metadata and idempotent close. |
| api/DocumentOutputHandle.kt | PRESENT | NEW/WRITING/PREPARED/COMMITTED/ABORTED state machine. |
| api/DocumentResourceMetadata.kt | PRESENT | Resource identity, name, MIME, byte length, modified time, revision and read-only. |
| api/DocumentIoFailure.kt | PRESENT | Typed provider/pipeline failures. |
| api/DocumentIoOperation.kt | PRESENT / GAP | Operation ID/stage/progress contract; not injected consistently everywhere. |

Do not duplicate editor-api DocumentSource, DocumentOpenOptions, DocumentSaveOptions, DocumentSnapshot, DocumentVersion or lifecycle DTOs.

### 2.3 provider — routing [P0–P1]

| File | Status | Responsibility |
|---|---|---|
| provider/StorageProviderRegistry.kt | PRESENT | Controlled registration, duplicate ID rejection and deterministic enumeration. |
| provider/DefaultDocumentProviderRouter.kt | PRESENT | Resolve one provider; reject unsupported/ambiguous routing. |
| provider/FileDocumentProvider.kt | PRESENT | Filesystem metadata, streaming input, sibling temp output and atomic move. |
| provider/DocumentProviderRevision.kt | PRESENT / GAP | Opaque revision helper; metadata still carries token as String. |
| provider/DocumentProviderFactory.kt | PRESENT | Default provider composition and host extensions. |

### 2.4 android — platform adapters [P1]

| File | Status | Responsibility |
|---|---|---|
| android/AndroidContentResolverAccess.kt | PRESENT | Isolate ContentResolver operations. |
| android/AndroidSafDocumentProvider.kt | PRESENT | SAF metadata, input and output; generic writes are not atomic. |
| android/AndroidUriDocumentSourceMapper.kt | PRESENT | Map editor-api URI behind Android boundary. |
| android/PersistableUriPermissionManager.kt | PRESENT | Least-privilege persisted SAF grants. |
| android/AndroidDocumentObserver.kt | PRESENT | ContentObserver source-change observation. |

### 2.5 load — streaming open [P1]

| File | Status | Responsibility |
|---|---|---|
| load/DocumentOpenCoordinator.kt | PRESENT | Provider resolution, load plan, lifecycle and cancellation. |
| load/StreamingDocumentLoader.kt | PRESENT | Bounded read, decode, EOL tracking and builder feed. |
| load/DocumentLoadPlan.kt | PRESENT | Resolved input/provider/encoding/options. |
| load/DocumentLoadResult.kt | PRESENT | Document, metadata and byte/character statistics. |
| load/DocumentInitialMetadata.kt | PRESENT | Source/encoding/BOM/EOL metadata. |
| load/DocumentLoadProgress.kt | PRESENT | Stage and byte/character progress. |
| load/PieceTreeDocumentBuilder.kt | PRESENT | Bridge decoded chunks into document-engine Piece Tree builder. |

### 2.6 encoding [P1–P2]

| File | Status | Responsibility |
|---|---|---|
| encoding/EncodingProbe.kt | PRESENT | Bounded sample/BOM/candidate charset probe. |
| encoding/EncodingSelectionPolicy.kt | PRESENT | Select, request confirmation or reject based on evidence. |
| encoding/BomCodec.kt | PRESENT | BOM recognition and output bytes. |
| encoding/TextDecoderPipeline.kt | PRESENT | Stateful incremental decoder and malformed/unmappable policy. |
| encoding/TextEncoderPipeline.kt | PRESENT | Stateful incremental encoder. |
| encoding/DecodeIssue.kt | PRESENT | Decode issue category, source offset and lossiness. |
| encoding/EncodingChangeCoordinator.kt | PRESENT / GAP | Output encoding preview/apply; source re-decode requires atomic reload. |
| encoding/LosslessByteSpanStore.kt | PRESENT / GAP | Opaque-byte primitive not connected to document-engine semantics. |

### 2.7 metadata [P2]

| File | Status | Responsibility |
|---|---|---|
| metadata/LineEndingKind.kt | PRESENT | LF/CRLF/CR values. |
| metadata/LineEndingTracker.kt | PRESENT | Incremental EOL detection across chunk seams. |
| metadata/LineEndingMap.kt | PRESENT | Packed per-terminator map. |
| metadata/FinalNewlineMetadata.kt | PRESENT | Original final-newline state and output override. |
| metadata/DocumentIoMetadataStore.kt | PRESENT | Bounded metadata store keyed by DocumentId. |
| metadata/InsertedLineEndingPolicy.kt | PRESENT / HOST_WIRE | Inserted newline policy; edit transaction integration is host-owned. |

### 2.8 save [P3]

| File | Status | Responsibility |
|---|---|---|
| save/DocumentSaveCoordinator.kt | PRESENT | Per-document save/Save As, snapshot version and conflict coordination. |
| save/StreamingDocumentSaver.kt | PRESENT | Bounded snapshot reads, EOL serialization, encoding and output. |
| save/DocumentSerializationPlan.kt | PRESENT | Charset/BOM/EOL/final-newline/whitespace policy. |
| save/DocumentOutputCommitter.kt | PRESENT | Prepare/commit/abort orchestration. |
| save/AtomicFileOutputHandle.kt | PRESENT | Filesystem atomic-output wrapper. |
| save/SaveVersionCheckpoint.kt | PRESENT | Exact snapshot version and source metadata. |
| save/SaveConflictDetector.kt | PRESENT | Provider revision comparison and metadata fallback. |
| save/SaveProgress.kt | PRESENT | Snapshot/output byte progress and stage. |

### 2.9 external [P4]

| File | Status | Responsibility |
|---|---|---|
| external/ExternalDocumentChangeMonitor.kt | PRESENT | Revalidate provider revision/size/mtime and emit change DTO. |
| external/ExternalChangeDebouncer.kt | PRESENT | Coalesce bursts while retaining final observation. |
| external/DocumentReloadCoordinator.kt | PRESENT / HOST_WIRE | Prepare replacement and call host atomic Piece Tree replacement. |
| external/DocumentReloadConflictResolver.kt | PRESENT | Clean/dirty reload choices. |
| external/ExternalDocumentFingerprint.kt | PRESENT / GAP | Cancellable SHA-256 primitive; not fully integrated as monitor fallback. |

### 2.10 recovery [P5]

| File | Status | Responsibility |
|---|---|---|
| recovery/RecoveryRecord.kt | PRESENT | Identity, sequence, version chain, origin, edits and checkpoint reference. |
| recovery/RecoveryJournalStore.kt | PRESENT | Append/sync/last-record/iterate/truncate/delete contract. |
| recovery/FileRecoveryJournalStore.kt | PRESENT | Single append-only journal, framing, sync and compaction. |
| recovery/RecoveryJournalCodec.kt | PRESENT | Bounded binary framing, schema and CRC32. |
| recovery/RecoveryJournalWriter.kt | PRESENT | Bounded ordered writer, group commit and version-checked cleanup. |
| recovery/RecoveryCheckpoint.kt | PRESENT | Snapshot/source/encoding/newline checkpoint metadata. |
| recovery/RecoveryCheckpointStore.kt | PRESENT | Checkpoint store contract. |
| recovery/FileRecoveryCheckpointStore.kt | PRESENT | Stream checkpoint, checksum, sidecar and atomic replacement. |
| recovery/RecoveryCoordinator.kt | PRESENT / HOST_WIRE | Subscribe to committed transactions and enqueue records/checkpoints. |
| recovery/RecoveryIntegrityValidator.kt | PRESENT | Checksum, sequence and version-chain validation. |
| recovery/RecoveryReplayEngine.kt | PRESENT / HOST_WIRE | Replay edits; checkpoint restore requires host callback. |
| recovery/RecoveryRetentionManager.kt | PRESENT | Session/total/per-document retention selection. |
| recovery/RecoverySessionCatalog.kt | PRESENT | File-backed session enumeration and integrity metadata. |
| recovery/RecoveryConflictResolver.kt | PRESENT | Source-revision conflict choices. |
| recovery/RecoveryCleanupCoordinator.kt | PRESENT | Queue-ordered cleanup after exact durable save. |

### 2.11 internal [P0–P6]

| File | Status | Responsibility |
|---|---|---|
| internal/IoBufferPool.kt | PRESENT | Bounded reusable byte-buffer leases. |
| internal/BoundedInputReader.kt | PRESENT | Short/zero-read handling and cancellation. |
| internal/StreamCopyEngine.kt | PRESENT | Bounded backpressure-aware stream copy. |
| internal/ChecksumEngine.kt | PRESENT | SHA-256/CRC32 and incremental digest. |
| internal/IoDispatcher.kt | PRESENT / GAP | Dispatcher bundle; some components still inject dispatchers independently. |
| internal/IoMetricsRecorder.kt | PRESENT | Bounded latency samples, p50/p95/p99 and counters. |

## 3. Existing test source map

### API/provider
- TestDocumentFactory.kt
- api/DocumentInputHandleLifecycleTest.kt
- api/DocumentOutputHandleStateTest.kt
- api/DocumentProviderContractTest.kt
- provider/FileDocumentProviderTest.kt
- provider/InMemoryDocumentProvider.kt (test fixture)
- provider/InMemoryDocumentProviderTest.kt
- provider/StorageProviderRegistryTest.kt

### Load/encoding/metadata
- load/DocumentOpenCoordinatorTest.kt
- load/PieceTreeDocumentBuilderTest.kt
- load/StreamingDocumentLoaderTest.kt
- encoding/BomCodecTest.kt
- encoding/EncodingChangeCoordinatorTest.kt
- encoding/EncodingProbeTest.kt
- encoding/LosslessByteSpanStoreTest.kt
- encoding/TextDecoderPipelineTest.kt
- encoding/TextEncoderPipelineTest.kt
- metadata/DocumentIoMetadataStoreTest.kt
- metadata/FinalNewlineMetadataTest.kt
- metadata/LineEndingRoundTripTest.kt
- metadata/LineEndingTrackerTest.kt

### Save/external/recovery
- save/AtomicFileOutputHandleTest.kt
- save/AtomicSaveFailureTest.kt
- save/DocumentSaveCoordinatorTest.kt
- save/SaveAsSourceIdentityTest.kt
- save/SaveConflictDetectorTest.kt
- save/StreamingDocumentSaverTest.kt
- external/DocumentReloadConflictResolverTest.kt
- external/DocumentReloadCoordinatorTest.kt
- external/ExternalDocumentChangeMonitorTest.kt
- external/ExternalFingerprintTest.kt
- recovery/RecoveryCheckpointStoreTest.kt
- recovery/RecoveryConflictResolverTest.kt
- recovery/RecoveryCrashFaultInjectionTest.kt
- recovery/RecoveryIntegrityValidatorTest.kt
- recovery/RecoveryJournalCodecTest.kt
- recovery/RecoveryJournalWriterTest.kt
- recovery/RecoveryLargeDocumentTest.kt
- recovery/RecoveryReplayEngineTest.kt
- recovery/RecoveryRetentionManagerTest.kt

### Integration/metrics/benchmarks
- integration/DocumentIo100MiBTest.kt
- integration/DocumentIoCancellationMatrixTest.kt
- integration/DocumentIoLifecycleIntegrationTest.kt
- integration/DocumentIoMillionLinesTest.kt
- integration/DocumentIoRoundTripTest.kt
- internal/IoMetricsRecorderTest.kt
- benchmark/DocumentOpenBenchmark.kt
- benchmark/DocumentSaveBenchmark.kt
- benchmark/RecoveryBenchmark.kt
- androidTest/.../android/DocumentIoSafDeviceTest.kt

## 4. Required follow-up source map — gaps, not existing files

Do not add these blindly. Verify that no current class already owns the responsibility before creating a new file.

| Proposed file | Phase | Requirement |
|---|---|---|
| provider/ProviderIdentityNormalizer.kt | P0 | Provider-owned URI normalization without identity collisions. |
| provider/ProviderCapabilityResolver.kt | P0 | Conservative handling of UNKNOWN capabilities. |
| load/DocumentOpenConsistencyGuard.kt | P1 | Detect source revision changes during open; reject/retry torn reads. |
| internal/IoOperationScope.kt | P0 | Shared structured cancellation/cleanup if current operation DTO is insufficient. |
| encoding/EncodingRoundTripValidator.kt | P2 | Validate representability and byte-exact round-trip claims. |
| encoding/SourceReDecodePlan.kt | P2 | Immutable re-decode plan routed through atomic reload. |
| metadata/LineEndingEditReconciler.kt | P2 | Only if host cannot own EOL metadata reconciliation for committed edits. |
| encoding/OpaqueByteSpanCodec.kt | FUTURE | Only after editor-api/document-engine define opaque span semantics. |
| save/OutputCommitCapabilityPolicy.kt | P3 | Explicit atomic/non-atomic guarantee negotiation. |
| save/SaveOperationRegistry.kt | P3 | Same-target serialization if current coordinator scope is insufficient. |
| external/ExternalObservationPolicy.kt | P4 | Watch/poll/fingerprint fallback and battery-aware cadence. |
| external/ExternalChangeSourceRegistry.kt | P4 | Register/unregister provider watchers with document lifecycle. |
| external/DocumentReloadTransaction.kt | P4 | Host adapter contract for atomic replacement and rollback. |
| recovery/RecoveryJournalHeader.kt | P5 | Explicit file header/schema/session identity if codec lacks it. |
| recovery/RecoveryJournalRotationManager.kt | FUTURE | Segmented journal only after crash-safe manifest design. |
| recovery/RecoveryQuarantineStore.kt | P5 | Bounded preservation of corrupt tail and explicit cleanup. |
| recovery/RecoveryStartupScanner.kt | P5 | Enumerate sessions, validate checkpoint/journal and expose valid prefix. |
| recovery/RecoveryDurabilityState.kt | P5 | Accepted vs durable sequence and degraded durability status. |
| internal/IoTraceSink.kt | P6 | Structured trace events with URI/content redaction. |
| internal/IoBenchmarkFixtures.kt | P6 | Synthetic large fixtures without checked-in huge binaries. |
| integration/DocumentIoHostBinding.kt | P7 | Bind reload swap, recovery restore/catalog and transaction listeners. |
| integration/DocumentIoRuntimeHealth.kt | P7 | Host-visible provider/recovery/monitor health. |

## 5. Scenario-to-source ownership

| Scenario | Primary path |
|---|---|
| Open local file | lifecycle → router → FileDocumentProvider → open coordinator → probe/decoder → PieceTreeDocumentBuilder |
| Open SAF/cloud URI | lifecycle → router → AndroidSafDocumentProvider → open coordinator → decoder/builder |
| Read-only preview | provider metadata → DocumentOpenOptions → document mutation boundary |
| Encoding selection | EncodingProbe → EncodingSelectionPolicy → TextDecoderPipeline |
| Preserve mixed EOL | LineEndingTracker → LineEndingMap → metadata store → StreamingDocumentSaver |
| Save original | lifecycle → DocumentSaveCoordinator → SaveConflictDetector → StreamingDocumentSaver → output committer |
| Save As | same save chain with destination provider; update identity after commit |
| External edit | AndroidDocumentObserver/provider watch → monitor/debouncer → host conflict/reload |
| Crash recovery | committed transaction listener → RecoveryCoordinator → JournalWriter/Store → checkpoint/replay |
| Large file | BoundedInputReader + codec + Piece Tree builder; paging remains in document-paging |
| Cancellation | operation scope + handle ownership + finally cleanup through every pipeline |
| Performance | IoMetricsRecorder + benchmark fixtures + host trace sink |

## 6. Completion gates

| Gate | Evidence |
|---|---|
| SOURCE | Required production/test paths exist and map matches tree. |
| BUILD | Exact-head compileDebugKotlin and test compilation pass. |
| UNIT_TEST | Module tests pass, including fault injection and large fixtures. |
| INSTRUMENTED | SAF tests pass on supported Android API/provider combinations. |
| DEVICE | Real-device permission, cloud provider, large-file, crash and external-change cases pass. |
| PERF | p50/p95/p99, heap/RSS, allocations/GC, throughput and durability lag meet measured baselines. |
| HOST_WIRE | Host supplies reload swap, recovery restore/catalog and transaction-listener wiring. |

No gate can be inferred from stale commits, source presence or test source presence.