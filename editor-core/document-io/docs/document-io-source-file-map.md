# Document I/O — Production and Test Source File Map

> Module: `:editor-core:document-io`
> Base package: `com.zerostudio.idea.editor.document.io`
> Implementation branch: `design/document-io-complete-architecture`
> Main-branch baseline: scaffold only. This branch adds the source listed below.
> Validation status: source and test files are present; Gradle compile, unit tests and device tests have not yet been verified.

## 1. Module contract

**Owns:** provider access, stream handles, open/decode pipeline, encoding selection, BOM and line-ending fidelity, stream save/atomic commit, external change observation, reload orchestration, recovery journal/checkpoint/replay, and I/O metrics.

**Consumes:** `:editor-core:editor-api` lifecycle/encoding/document contracts and `:editor-core:document-engine` Piece Tree builder/document implementation.

**Must not own:** Piece Tree internals, authoritative text, undo/redo, page cache/prefetch, cursor/selection, editor commands, layout/rendering, LSP, Compose, project tree, file-picker UI.

**Dependency rule:** `document-io → editor-api + document-engine + coroutines`. Android framework details remain behind the `android` adapter package.

Status labels:
- `SOURCE`: production implementation file exists on this branch.
- `TEST_SOURCE`: test source exists; this does not mean it has passed.
- `HOST_INTEGRATION`: host callback or platform registration is required.
- `NOT_WIRED`: primitive exists but is not connected to the full runtime path.
- `BUILD_PENDING`: no successful Gradle compile/test evidence yet.

## 2. Production source map

### 2.1 Root lifecycle composition

| File | Status | Responsibility |
|---|---|---|
| `DocumentIoLifecycleController.kt` | SOURCE / HOST_INTEGRATION | Compose open, save, Save As, reload and external-change services behind the existing editor-api lifecycle contract. |

### 2.2 api — provider and handle abstractions [P0]

| File | Status | Responsibility |
|---|---|---|
| `api/DocumentProvider.kt` | SOURCE | Provider identity, source matching, capabilities, metadata, input and output operations. |
| `api/DocumentProviderCapabilities.kt` | SOURCE | SUPPORTED/UNSUPPORTED/UNKNOWN capability states; atomic replace helper. |
| `api/DocumentInputHandle.kt` | SOURCE | InputStream ownership, source metadata and idempotent close. |
| `api/DocumentOutputHandle.kt` | SOURCE | NEW/WRITING/PREPARED/COMMITTED/ABORTED state machine, prepare/commit/abort and cleanup. |
| `api/DocumentResourceMetadata.kt` | SOURCE | URI identity, display name, MIME, byte length, modified time, provider revision and read-only state. |
| `api/DocumentIoFailure.kt` | SOURCE | Typed provider/pipeline failures and cause preservation. |
| `api/DocumentIoOperation.kt` | SOURCE / NOT_WIRED | Operation ID, stage and progress model; not yet threaded through every coordinator. |

No duplicate `DocumentSource`, `DocumentOpenOptions`, `DocumentSaveOptions`, `DocumentSnapshot`, `DocumentVersion`, or encoding DTOs. They remain owned by editor-api.

### 2.3 provider — resource routing and implementations [P0–P1]

| File | Status | Responsibility |
|---|---|---|
| `provider/StorageProviderRegistry.kt` | SOURCE | Controlled provider registration, duplicate ID rejection and deterministic provider list. |
| `provider/DefaultDocumentProviderRouter.kt` | SOURCE | Resolve one provider; reject unsupported or ambiguous routing. |
| `provider/FileDocumentProvider.kt` | SOURCE | Filesystem metadata, streaming input, sibling temp output and atomic move. |
| `provider/DocumentProviderRevision.kt` | SOURCE / NOT_WIRED | Opaque revision value helper; current metadata contract still carries the token as String. |
| `provider/DocumentProviderFactory.kt` | SOURCE | Compose default provider set and host extensions. |
| `src/test/.../provider/InMemoryDocumentProvider.kt` | TEST_SOURCE | Deterministic in-memory provider with revision and atomic-output behavior; deliberately excluded from production sources. |

### 2.4 android — Android storage adapters [P1]

| File | Status | Responsibility |
|---|---|---|
| `android/AndroidSafDocumentProvider.kt` | SOURCE | ContentResolver input/output and per-document read-only metadata; generic SAF atomic replace is explicitly unsupported. |
| `android/AndroidContentResolverAccess.kt` | SOURCE | Isolate ContentResolver query/open operations and tolerate incomplete provider projections. |
| `android/AndroidUriDocumentSourceMapper.kt` | SOURCE | Convert Android Uri to editor-api DocumentSource and back. |
| `android/PersistableUriPermissionManager.kt` | SOURCE | Acquire/release persistable URI grants only when the persistable flag is present. |
| `android/AndroidDocumentObserver.kt` | SOURCE | ContentObserver adapter; callbacks are hints and must be revalidated. |

No Activity, Intent, picker UI or application-global Context singleton in the core API.

### 2.5 load — open orchestration and streaming ingestion [P1]

| File | Status | Responsibility |
|---|---|---|
| `load/DocumentOpenCoordinator.kt` | SOURCE | Per-URI open serialization, provider selection, encoding selection and ownership transfer. |
| `load/StreamingDocumentLoader.kt` | SOURCE | Bounded decoding into one Piece Tree owner; applies large-document page/cache policy and closes input ownership. |
| `load/DocumentLoadPlan.kt` | SOURCE | Immutable source, handle, charset, BOM and open options. |
| `load/DocumentLoadResult.kt` | SOURCE | Loaded document plus byte/character counts and source metadata. |
| `load/PieceTreeDocumentBuilder.kt` | SOURCE | Adapter to document-engine incremental Piece Tree builder. |
| `load/DocumentInitialMetadata.kt` | SOURCE | Source encoding/BOM/EOL/final-newline/revision and open-time EOL policy. |
| `load/DocumentLoadProgress.kt` | SOURCE | Stage, bytes read/known total and decoded-character progress. |

The lifecycle interface is composed by `DocumentIoLifecycleController`; the open coordinator is intentionally not a second lifecycle controller.

### 2.6 encoding — detection and codec pipeline [P1–P2]

| File | Status | Responsibility |
|---|---|---|
| `encoding/EncodingProbe.kt` | SOURCE | Bounded 1 MiB sample and pushback for the decoder. |
| `encoding/EncodingSelectionPolicy.kt` | SOURCE | Explicit hint/BOM/detector recommendation/project-default precedence. |
| `encoding/TextDecoderPipeline.kt` | SOURCE | Incremental CharsetDecoder with explicit reject/replace policies and dispatcher. |
| `encoding/TextEncoderPipeline.kt` | SOURCE | Incremental CharsetEncoder, surrogate carry, stateful flush and BOM-inclusive byte count. |
| `encoding/BomCodec.kt` | SOURCE | UTF BOM strip/write and generic UTF-16/32 endian normalization. |
| `encoding/DecodeIssue.kt` | SOURCE / NOT_WIRED | Invalid-byte issue descriptor; decoder does not yet emit a complete issue stream. |
| `encoding/LosslessByteSpanStore.kt` | SOURCE / NOT_WIRED | Explicitly bounded opaque-byte retention primitive; no OPAQUE decode policy exists in editor-api yet. |
| `encoding/EncodingChangeCoordinator.kt` | SOURCE / HOST_INTEGRATION | Output-encoding preview/apply and replacement diagnostics; REDECODE_SOURCE currently returns SOURCE_BYTES_UNAVAILABLE pending reload transaction integration. |

The module reuses editor-api `TextEncodingRegistry`, `TextEncodingDetectionService`, detection reports and `DocumentEncodingController`.

### 2.7 metadata — newline and source fidelity [P2]

| File | Status | Responsibility |
|---|---|---|
| `metadata/LineEndingKind.kt` | SOURCE | LF/CRLF/CR values. |
| `metadata/LineEndingTracker.kt` | SOURCE | Incremental CR/LF detection across chunk seams and distribution counts. |
| `metadata/LineEndingMap.kt` | SOURCE | Two-bit packed per-terminator map; does not allocate one object per line. |
| `metadata/FinalNewlineMetadata.kt` | SOURCE | Original final-newline state and output override. |
| `metadata/DocumentIoMetadataStore.kt` | SOURCE | Bounded LRU metadata store keyed by DocumentId. |
| `metadata/InsertedLineEndingPolicy.kt` | SOURCE / NOT_WIRED | Previous-line/dominant/configured inserted separator policy; editor edit integration remains host-side. |

### 2.8 save — serialization and persistence [P3]

| File | Status | Responsibility |
|---|---|---|
| `save/DocumentSaveCoordinator.kt` | SOURCE | Per-document serialized save/Save As, exact snapshot version, conflict detection and optional recovery cleanup. |
| `save/StreamingDocumentSaver.kt` | SOURCE | Bounded snapshot reads → EOL serialization → encoder → output handle. |
| `save/DocumentSerializationPlan.kt` | SOURCE | Output charset/BOM/EOL/final-newline/whitespace policy. |
| `save/DocumentOutputCommitter.kt` | SOURCE | Prepare/commit/abort orchestration. |
| `save/AtomicFileOutputHandle.kt` | SOURCE | File provider atomic-output wrapper. |
| `save/SaveVersionCheckpoint.kt` | SOURCE | Exact snapshot version and source metadata checkpoint. |
| `save/SaveConflictDetector.kt` | SOURCE | Provider revision comparison with size/mtime fallback. |
| `save/SaveProgress.kt` | SOURCE | Snapshot/output bytes and save stage. |

Output transforms do not mutate in-memory text. SAF output with `atomicReplace=true` fails explicitly.

### 2.9 external — change observation and reload [P4]

| File | Status | Responsibility |
|---|---|---|
| `external/ExternalDocumentChangeMonitor.kt` | SOURCE | Revalidate provider revision/size/mtime and emit external-change DTO. |
| `external/ExternalChangeDebouncer.kt` | SOURCE | Quiet-period coalescing without dropping the final observation. |
| `external/DocumentReloadCoordinator.kt` | SOURCE / HOST_INTEGRATION | Open temporary replacement and invoke host-provided atomic Piece Tree replacement callback. |
| `external/DocumentReloadConflictResolver.kt` | SOURCE | Dirty/clean reload choices and validation. |
| `external/ExternalDocumentFingerprint.kt` | SOURCE / NOT_WIRED | Cancellable SHA-256 fingerprint primitive; monitor currently uses provider metadata and does not automatically hash every source. |

### 2.10 recovery — durable unsaved work [P5]

| File | Status | Responsibility |
|---|---|---|
| `recovery/RecoveryRecord.kt` | SOURCE | Document/source identity, sequence, version chain, origin, edits and checkpoint reference. |
| `recovery/RecoveryJournalStore.kt` | SOURCE | Append/sync/last-record/iterate/truncate/delete contract. |
| `recovery/FileRecoveryJournalStore.kt` | SOURCE | Single append-only journal file, framed records, sync, compaction and tail read. |
| `recovery/RecoveryJournalCodec.kt` | SOURCE | Bounded binary framing, schema and CRC32. |
| `recovery/RecoveryJournalWriter.kt` | SOURCE | Bounded ordered writer, group commit, checkpoint commands and version-checked cleanup. |
| `recovery/RecoveryCheckpoint.kt` | SOURCE | Exact snapshot/source/encoding/newline checkpoint metadata. |
| `recovery/RecoveryCheckpointStore.kt` | SOURCE | Checkpoint store contract. |
| `recovery/FileRecoveryCheckpointStore.kt` | SOURCE | Stream checkpoint to file, checksum, metadata sidecar and atomic replacement. |
| `recovery/RecoveryCoordinator.kt` | SOURCE | Subscribe to committed transactions; enqueue edit records or exact-version full-replacement checkpoint. |
| `recovery/RecoveryIntegrityValidator.kt` | SOURCE | Validate checksum, sequence and version chain. |
| `recovery/RecoveryReplayEngine.kt` | SOURCE / HOST_INTEGRATION | Replay edits; full-replacement checkpoint restoration is delegated to host callback. |
| `recovery/RecoveryRetentionManager.kt` | SOURCE | Session/total/per-document retention selection and active/checkpoint protection. |
| `recovery/RecoverySessionCatalog.kt` | SOURCE | File-backed session enumeration and integrity metadata. |
| `recovery/RecoveryConflictResolver.kt` | SOURCE | Source-revision conflict policy choices. |
| `recovery/RecoveryCleanupCoordinator.kt` | SOURCE | Queue-ordered cleanup only when journal tail equals durable saved version. |

### 2.11 internal — shared bounded primitives [P0–P6]

| File | Status | Responsibility |
|---|---|---|
| `internal/IoBufferPool.kt` | SOURCE | Bounded byte buffer leases; buffers are cleared before reuse. |
| `internal/BoundedInputReader.kt` | SOURCE | Short/zero-read handling and cancellation checks. |
| `internal/StreamCopyEngine.kt` | SOURCE | Bounded backpressure-aware stream copy. |
| `internal/ChecksumEngine.kt` | SOURCE | SHA-256/CRC32 and incremental stream digest. |
| `internal/IoDispatcher.kt` | SOURCE / NOT_WIRED | Dispatcher bundle for host/test injection; some components still accept their own dispatcher. |
| `internal/IoMetricsRecorder.kt` | SOURCE | Bounded latency samples and p50/p95/p99 plus bytes/failure counters. |

## 3. Test source map

All tests below exist under `src/test` unless explicitly marked `src/androidTest`. Presence is not a passing test result.

### 3.1 Contract/provider tests

- `api/DocumentProviderContractTest.kt`
- `api/DocumentInputHandleLifecycleTest.kt`
- `api/DocumentOutputHandleStateTest.kt`
- `provider/StorageProviderRegistryTest.kt`
- `provider/FileDocumentProviderTest.kt`
- `provider/InMemoryDocumentProviderTest.kt`

### 3.2 Load/codec/metadata tests

- `load/StreamingDocumentLoaderTest.kt`
- `load/DocumentOpenCoordinatorTest.kt`
- `load/PieceTreeDocumentBuilderTest.kt`
- `encoding/EncodingProbeTest.kt`
- `encoding/EncodingChangeCoordinatorTest.kt`
- `encoding/TextDecoderPipelineTest.kt`
- `encoding/TextEncoderPipelineTest.kt`
- `encoding/BomCodecTest.kt`
- `encoding/LosslessByteSpanStoreTest.kt`
- `metadata/LineEndingTrackerTest.kt`
- `metadata/LineEndingRoundTripTest.kt`
- `metadata/FinalNewlineMetadataTest.kt`
- `metadata/DocumentIoMetadataStoreTest.kt`

### 3.3 Save/external tests

- `save/StreamingDocumentSaverTest.kt`
- `save/DocumentSaveCoordinatorTest.kt`
- `save/AtomicFileOutputHandleTest.kt`
- `save/AtomicSaveFailureTest.kt`
- `save/SaveAsSourceIdentityTest.kt`
- `save/SaveConflictDetectorTest.kt`
- `external/ExternalDocumentChangeMonitorTest.kt`
- `external/ExternalFingerprintTest.kt`
- `external/DocumentReloadCoordinatorTest.kt`
- `external/DocumentReloadConflictResolverTest.kt`

### 3.4 Recovery tests

- `recovery/RecoveryJournalCodecTest.kt`
- `recovery/RecoveryJournalWriterTest.kt`
- `recovery/RecoveryReplayEngineTest.kt`
- `recovery/RecoveryIntegrityValidatorTest.kt`
- `recovery/RecoveryCheckpointStoreTest.kt`
- `recovery/RecoveryCrashFaultInjectionTest.kt`
- `recovery/RecoveryRetentionManagerTest.kt`
- `recovery/RecoveryConflictResolverTest.kt`
- `recovery/RecoveryLargeDocumentTest.kt`

### 3.5 Cross-cutting acceptance and benchmarks

- `integration/DocumentIoRoundTripTest.kt`
- `integration/DocumentIoLifecycleIntegrationTest.kt`
- `integration/DocumentIoCancellationMatrixTest.kt`
- `integration/DocumentIo100MiBTest.kt`
- `integration/DocumentIoMillionLinesTest.kt`
- `internal/IoMetricsRecorderTest.kt`
- `benchmark/DocumentOpenBenchmark.kt`
- `benchmark/DocumentSaveBenchmark.kt`
- `benchmark/RecoveryBenchmark.kt`
- `src/androidTest/.../android/DocumentIoSafDeviceTest.kt`

## 4. Integration contracts and remaining gates

1. **Reload:** `DocumentReloadCoordinator` deliberately requires a host callback because editor-api exposes no public atomic Piece Tree replacement primitive. The host callback must replace the existing clean document atomically or reject without mutation.
2. **Recovery full replacement:** the writer stores an exact-version checkpoint. Replay requires a host restore callback that restores the checkpoint and sets the exact recorded DocumentVersion.
3. **Encoding:** output-encoding preview/apply is implemented. Source re-decode is not; the current controller rejects it until a reload transaction can replace the document atomically.
4. **Invalid bytes:** strict reject and replacement decoding are implemented. `LosslessByteSpanStore` and `DecodeIssue` are primitives only; editor-api currently has no opaque-byte decode policy, so byte-exact malformed-input round trip is not claimed.
5. **External fingerprint:** the incremental SHA-256 utility exists, but the monitor currently relies on provider revision/size/mtime; fingerprint persistence and automatic fallback remain integration work.
6. **Inserted EOL policy:** the selector exists but editor edit-command insertion is owned by the host/editor runtime.
7. **Android SAF:** generic ContentResolver writes are non-atomic. Atomic save requests are rejected; device tests still need to run against real document providers.
8. **Validation:** run module compile, unit tests, Android instrumentation and 100 MiB acceptance on the exact PR head. No pass result is claimed here.

## 5. Completion gates

| Gate | Required evidence |
|---|---|
| SOURCE | All production and test files exist; source map matches tree. |
| BUILD | `:editor-core:document-io:compileDebugKotlin` and test compilation pass on exact head. |
| UNIT_TEST | Module unit tests pass, including recovery and large-document tests. |
| INSTRUMENTED | Android SAF test passes on supported API levels/providers. |
| DEVICE | Large-file open/save/recovery, cancellation, permissions and external-change tests pass on physical devices. |
| PERF | p50/p95/p99, peak heap/RSS, allocation/GC and I/O metrics meet project baselines. |

A file being present does not satisfy BUILD, UNIT_TEST, INSTRUMENTED, DEVICE or PERF.
