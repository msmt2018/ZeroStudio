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
| integration/DocumentIoHostBinding.kt | PRESENT / HOST_WIRE | Owns per-document recovery subscriptions/observers, startup scan callback and host checkpoint-restore callback. |
| integration/DocumentIoRuntimeHealth.kt | PRESENT / HOST_WIRE | Host-visible provider/open/save/observer/recovery health snapshot contract. |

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
| provider/ProviderIdentityNormalizer.kt | PRESENT | Stable resource lock key; preserves provider-sensitive path/query identity. |
| provider/ProviderCapabilityResolver.kt | PRESENT | Conservative tri-state capability decisions; UNKNOWN is not assumed supported. |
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
| load/DocumentOpenCoordinator.kt | PRESENT | Provider resolution, canonical identity lock, consistency validation and cancellation. |
| load/DocumentOpenConsistencyGuard.kt | PRESENT | Rejects torn reads when provider revision/available metadata changes during open. |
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
| encoding/EncodingRoundTripValidator.kt | PRESENT | Bounded sample strict decode/encode byte-exact evidence. |
| encoding/SourceReDecodePlan.kt | PRESENT | Immutable destructive re-decode request. |
| encoding/SourceReDecodeCoordinator.kt | PRESENT / HOST_WIRE | Reopens original provider bytes, strictly decodes with target encoding/BOM and delegates the destructive swap to the host atomic replacement transaction. |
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
| save/DocumentSaveCoordinator.kt | PRESENT | Per-document save/Save As, snapshot version, target serialization and capability preflight. |
| save/OutputCommitCapabilityPolicy.kt | PRESENT | Strict atomic guarantee negotiation; explicit non-atomic opt-in only. |
| save/SaveOperationRegistry.kt | PRESENT | Serializes concurrent writes targeting the same normalized resource. |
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
| external/ExternalDocumentChangeMonitor.kt | PRESENT | Revalidate provider revision/size/mtime and use the open-time SHA-256 fingerprint fallback when provider observation metadata is insufficient. |
| external/ExternalObservationPolicy.kt | PRESENT | Resolves observer/poll/fingerprint cadence from tri-state provider capability. |
| external/ExternalChangeSourceRegistry.kt | PRESENT / HOST_WIRE | Owns document-scoped provider watcher registrations and cleanup. |
| external/ExternalObservationScheduler.kt | PRESENT / HOST_WIRE | Cancellable document-scoped polling fallback; host supplies policy and lifecycle start/stop. |
| external/DocumentReloadTransaction.kt | PRESENT / HOST_WIRE | Explicit host contract for atomic Piece Tree replacement. |
| external/ExternalChangeDebouncer.kt | PRESENT | Coalesce bursts while retaining final observation. |
| external/DocumentReloadCoordinator.kt | PRESENT / HOST_WIRE | Prepare replacement and call host atomic Piece Tree replacement. |
| external/DocumentReloadConflictResolver.kt | PRESENT | Clean/dirty reload choices. |
| external/ExternalDocumentFingerprint.kt | PRESENT | Cancellable SHA-256 primitive integrated with open-time source fingerprints and monitor fallback. |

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
| recovery/RecoveryStartupScanner.kt | PRESENT | Startup inventory includes fully corrupt journals without valid identity records and preserves corrupt tails before truncation. |
| recovery/RecoveryQuarantineStore.kt | PRESENT | Bounded preservation of corrupt journal tail without mutating source journal. |
| recovery/RecoveryDurabilityState.kt | PRESENT | Accepted/durable sequence, queue depth and degraded-state contract. |
| recovery/RecoveryConflictResolver.kt | PRESENT | Source-revision conflict choices. |
| recovery/RecoveryCleanupCoordinator.kt | PRESENT | Queue-ordered cleanup after exact durable save. |

### 2.11 internal [P0–P6]

| File | Status | Responsibility |
|---|---|---|
| internal/IoBufferPool.kt | PRESENT | Bounded reusable byte-buffer leases. |
| internal/BoundedInputReader.kt | PRESENT | Short/zero-read handling and cancellation. |
| internal/StreamCopyEngine.kt | PRESENT | Bounded backpressure-aware stream copy. |
| internal/ChecksumEngine.kt | PRESENT | SHA-256/CRC32 and incremental digest. |
| internal/IoDispatcher.kt | PRESENT | Shared read/write/codec dispatcher bundle consumed through DocumentIoRuntime by loader, file provider and recovery stores. |
| internal/IoMetricsRecorder.kt | PRESENT | Bounded latency samples, p50/p95/p99 and counters. |
| internal/IoOperationScope.kt | PRESENT | Structured cancellation boundary for one I/O operation. |
| internal/IoTraceSink.kt | PRESENT | Redacted structured trace events without URI/content/credential fields. |
| internal/IoBenchmarkFixtures.kt | PRESENT | Synthetic large stream fixtures without checked-in large binaries. |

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
- load/DocumentOpenConsistencyGuardTest.kt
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
- recovery/RecoveryDurabilityStateTest.kt
- recovery/RecoveryQuarantineStoreTest.kt
- recovery/RecoveryStartupScannerTest.kt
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
- provider/ProviderIdentityNormalizerTest.kt
- provider/ProviderCapabilityResolverTest.kt
- encoding/EncodingRoundTripValidatorTest.kt
- save/OutputCommitCapabilityPolicyTest.kt
- save/SaveOperationRegistryTest.kt
- external/ExternalObservationPolicyTest.kt
- internal/IoBenchmarkFixturesTest.kt
- internal/DocumentIoRuntimeTest.kt
- internal/IoOperationScopeTest.kt
- internal/IoBenchmarkFixturesTest.kt
- internal/IoMetricsRecorderTest.kt
- benchmark/DocumentOpenBenchmark.kt
- benchmark/DocumentSaveBenchmark.kt
- benchmark/RecoveryBenchmark.kt
- androidTest/.../android/DocumentIoSafDeviceTest.kt

## 4. Required follow-up source map — gaps, not existing files

Do not add these blindly. Verify that no current class already owns the responsibility before creating a new file.

| Proposed file | Phase | Requirement |
|---|---|---|
| provider/ProviderIdentityNormalizer.kt | P0 | IMPLEMENTED. Provider-owned URI normalization without identity collisions. |
| provider/ProviderCapabilityResolver.kt | P0 | IMPLEMENTED. Conservative handling of UNKNOWN capabilities. |
| load/DocumentOpenConsistencyGuard.kt | P1 | IMPLEMENTED. Detect source revision changes during open; reject torn reads. |
| internal/IoOperationScope.kt | P0 | IMPLEMENTED. Shared structured cancellation/cleanup boundary. |
| encoding/EncodingRoundTripValidator.kt | P2 | IMPLEMENTED for bounded samples; not a whole-file proof. |
| encoding/SourceReDecodePlan.kt | P2 | IMPLEMENTED as plan; host atomic reload routing remains HOST_WIRE. |
| metadata/LineEndingEditReconciler.kt | P2 | HOST-OWNED GAP. Do not add until editor transaction owner confirms document-io must own edit/EOL reconciliation. |
| encoding/OpaqueByteSpanCodec.kt | FUTURE | Intentionally not implemented until editor-api/document-engine define opaque span semantics. |
| save/OutputCommitCapabilityPolicy.kt | P3 | IMPLEMENTED and used by save coordinator. |
| save/SaveOperationRegistry.kt | P3 | IMPLEMENTED and used by save coordinator. |
| external/ExternalObservationPolicy.kt | P4 | IMPLEMENTED as policy; periodic scheduler/fingerprint integration remains HOST_WIRE. |
| external/ExternalChangeSourceRegistry.kt | P4 | IMPLEMENTED registry; host must register provider observers. |
| external/DocumentReloadTransaction.kt | P4 | IMPLEMENTED host adapter contract; host implementation remains required. |
| recovery/RecoveryJournalHeader.kt | P5 | NOT REQUIRED as a separate file: RecoveryJournalCodec already frames every record with magic, schema version, bounded payload length and CRC32. Session identity remains record-level. |
| recovery/RecoveryJournalRotationManager.kt | FUTURE | Intentionally deferred until crash-safe segmented manifest design exists. |
| recovery/RecoveryQuarantineStore.kt | P5 | IMPLEMENTED bounded tail preservation; scanner still needs byte-offset integration to automate it. |
| recovery/RecoveryStartupScanner.kt | P5 | IMPLEMENTED session/checkpoint scan; automatic quarantine offset integration remains. |
| recovery/RecoveryDurabilityState.kt | P5 | IMPLEMENTED state contract; writer metrics wiring remains. |
| internal/IoTraceSink.kt | P6 | IMPLEMENTED redacted trace contract; injection remains. |
| internal/IoBenchmarkFixtures.kt | P6 | IMPLEMENTED synthetic stream fixture factory. |
| integration/DocumentIoHostBinding.kt | P7 | IMPLEMENTED partial binding for transaction listeners and observer registrations; reload/recovery catalog restore still host-owned. |
| integration/DocumentIoRuntimeHealth.kt | P7 | IMPLEMENTED health DTO; runtime aggregation remains host-owned. |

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

## 7. Implementation pass status (2026-12-20)

The implementation branch currently contains 94 production Kotlin source files, 62 JVM test source files and one Android instrumentation test source file. The source tree includes the added provider identity/capability boundaries, open consistency guard, structured operation scope, encoding sample round-trip validator, save target registry and atomicity policy, external observation/source registries, host reload transaction contract, recovery startup scanner/quarantine/durability DTO, redacted trace sink, benchmark fixtures and host binding/health DTOs.

The following are intentionally not separate source files: `RecoveryJournalHeader.kt` because `RecoveryJournalCodec` already writes a magic/schema/length/checksum frame for each record; `RecoveryJournalRotationManager.kt` because segmented rotation requires a crash-safe manifest design; `OpaqueByteSpanCodec.kt` because opaque byte spans need editor-api/document-engine semantics; and `LineEndingEditReconciler.kt` because edit-to-EOL reconciliation remains owned by the host transaction boundary unless that ownership is explicitly moved.

Implemented source presence is not proof of complete wiring. In particular, provider watcher attachment, host construction/injection of one shared runtime, recovery durability state aggregation and concrete atomic Piece Tree replacement remain host integration gates. Source re-decode and periodic polling have implementation contracts and runtime coordinators but still require host wiring.