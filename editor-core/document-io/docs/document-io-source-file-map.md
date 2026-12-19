# Document I/O — Complete Source File Map

> Target module: `:editor-core:document-io`
> Base package: `com.zerostudio.idea.editor.document.io`
> Baseline: `main` as inspected on 2026-12-20.
> Current production Kotlin/Java files: **0**. Current test Kotlin/Java files: **0**. The module is a scaffold; every implementation entry below is planned, not existing.

## 1. Module contract

**Owns:** provider access, stream handles, open/decode pipeline, encoding selection, BOM and line-ending fidelity, stream save/atomic commit, external change observation, reload orchestration, recovery journal/checkpoint/replay, and I/O metrics.

**Consumes:** `:editor-core:editor-api` public document/lifecycle/encoding contracts and `:editor-core:document-engine` Piece Tree builder/document implementation.

**Must not own:** Piece Tree internals, authoritative text, undo/redo, page cache/prefetch, cursor/selection, editor commands, layout/rendering, LSP, Compose, project tree, file picker UI.

**Dependency rule:** `document-io → editor-api + document-engine + coroutines`. No dependency on presentation/runtime/LSP/language modules. Android framework details remain in the `android` adapter package and do not leak into public core contracts.

## 2. Existing module files

| Path | State | Responsibility |
|---|---|---|
| `README.md` | EXISTING | Module summary; must point to architecture and this map. |
| `build.gradle.kts` | EXISTING | Android library; API dependency on editor-api, implementation dependency on document-engine, coroutines and JUnit. |
| `src/main/AndroidManifest.xml` | EXISTING | Library manifest; keep minimal, add only permissions/components actually required by adapters. |
| `docs/document-io.md` | EXISTING / SPEC | Complete architecture, scenarios, performance, lifecycle and phases. |
| `docs/document-recovery.md` | EXISTING / SPEC | Recovery-specific requirements; must remain consistent with this map. |
| `docs/document-io-source-file-map.md` | SPEC | This implementation map. |

## 3. Production source map

### 3.1 api — stable provider and handle abstractions [P0]

Package: `api`

| File | State | Responsibility / contract |
|---|---|---|
| `api/DocumentProvider.kt` | NEW | Provider identity, URI scheme/authority match, capabilities and open/read/write/stat operations. Must not expose Android Context. |
| `api/DocumentProviderCapabilities.kt` | NEW | Read, write, seek, metadata, atomic replace, persistable permission, watch/change token and durability capabilities. Unknown is distinct from false. |
| `api/DocumentInputHandle.kt` | NEW | Owns InputStream and immutable source metadata; single close owner; length and revision may be unknown. |
| `api/DocumentOutputHandle.kt` | NEW | Owns temporary OutputStream and prepare/commit/abort state machine; idempotent terminal operations. |
| `api/DocumentResourceMetadata.kt` | NEW | Canonical resource identity, display name, MIME, source byte length, modification time, provider revision and read-only status. |
| `api/DocumentIoFailure.kt` | NEW | Typed provider and pipeline failures; preserve original cause and cancellation semantics. |
| `api/DocumentIoOperation.kt` | NEW | Operation ID, stage, progress snapshot and cancellation-safe progress reporting. |

No duplicate `DocumentSource`, `DocumentOpenOptions`, `DocumentSaveOptions`, `DocumentSnapshot`, `DocumentVersion`, or encoding DTOs; those already belong to editor-api.

### 3.2 provider — resource routing and implementations [P0–P1]

Package: `provider`

| File | State | Responsibility / contract |
|---|---|---|
| `provider/StorageProviderRegistry.kt` | NEW | Immutable/controlled provider registration, deterministic scheme/authority routing, duplicate provider ID rejection. |
| `provider/DefaultDocumentProviderRouter.kt` | NEW | Resolve a DocumentSource to exactly one provider; distinguish unsupported from ambiguous routing. |
| `provider/FileDocumentProvider.kt` | NEW | Regular filesystem provider; metadata, streaming read/write, sibling temp file and atomic move where supported. |
| `provider/InMemoryDocumentProvider.kt` | NEW | Deterministic test provider; configurable permissions, short reads, revisions, failure injection and atomicity. Production inclusion only if app memory documents require it. |
| `provider/DocumentProviderRevision.kt` | NEW | Opaque provider revision token and comparison semantics; never conflate with DocumentVersion. |
| `provider/DocumentProviderFactory.kt` | NEW | Compose default provider set from platform adapters and host extensions. |

### 3.3 android — Android storage adapters [P1]

Package: `android`

| File | State | Responsibility / contract |
|---|---|---|
| `android/AndroidSafDocumentProvider.kt` | NEW | SAF provider using ContentResolver streams and DocumentFile only where needed; handles virtual/read-only documents and provider flags. |
| `android/AndroidContentResolverAccess.kt` | NEW | Isolate ContentResolver query/open operations and cancellation/permission mapping. |
| `android/AndroidUriDocumentSourceMapper.kt` | NEW | Convert Android Uri to stable editor-api DocumentSource without exposing Uri to core pipeline. |
| `android/PersistableUriPermissionManager.kt` | NEW | Acquire/release persisted grants with explicit ownership and failure reporting. |
| `android/AndroidDocumentObserver.kt` | NEW | Optional observer adapter for supported local/provider resources; events are hints and must be revalidated. |

No Activity, Intent, file-picker UI or application-global Context singleton in the core API.

### 3.4 load — open orchestration and streaming ingestion [P1]

Package: `load`

| File | State | Responsibility / contract |
|---|---|---|
| `load/DocumentOpenCoordinator.kt` | NEW | Implements editor-api DocumentLifecycleController open path; per-document operation serialization and ownership transfer. |
| `load/StreamingDocumentLoader.kt` | NEW | Bounded InputStream read loop, cancellation, short/zero-read handling, backpressure and byte progress. |
| `load/DocumentLoadPlan.kt` | NEW | Immutable resolved provider, charset, BOM, malformed policy and document construction options. |
| `load/DocumentLoadResult.kt` | NEW | Internal typed result carrying document plus source metadata; no half-open document escapes. |
| `load/PieceTreeDocumentBuilder.kt` | NEW | Adapter to document-engine builder; append bounded decoded chunks and produce one authoritative document. |
| `load/DocumentInitialMetadata.kt` | NEW | Source charset/BOM/EOL/final-newline/revision metadata captured at open. |
| `load/DocumentLoadProgress.kt` | NEW | Stage, bytes read/known total, decoded bytes and completion; unknown total remains unknown. |

### 3.5 encoding — detection, codec pipeline and byte fidelity [P1–P2]

Package: `encoding`

| File | State | Responsibility / contract |
|---|---|---|
| `encoding/EncodingProbe.kt` | NEW | Bounded sample acquisition and delegation to editor-api detection service; no whole-file scan. |
| `encoding/EncodingSelectionPolicy.kt` | NEW | Resolve user hint, project preference and detector recommendation; ambiguous result requires confirmation. |
| `encoding/TextDecoderPipeline.kt` | NEW | Incremental CharsetDecoder, bounded buffers, chunk carry, malformed/unmappable policy and cancellation. |
| `encoding/TextEncoderPipeline.kt` | NEW | Incremental CharsetEncoder, bounded buffers, flush/stateful encoding and output byte count. |
| `encoding/BomCodec.kt` | NEW | Recognize/write BOM byte sequences and validate target charset compatibility. |
| `encoding/DecodeIssue.kt` | NEW | Source byte offset, length, malformed/unmappable category and chosen action; no raw content. |
| `encoding/LosslessByteSpanStore.kt` | NEW | Preserve opaque invalid source byte spans where reversible mode is enabled; explicit bounded storage and retrieval. |
| `encoding/EncodingChangeCoordinator.kt` | NEW | Implements DocumentEncodingController preview/apply using streaming codecs and version checks. |

Do not create another Charset registry or detection DTO layer; editor-api already defines TextEncodingRegistry, TextEncodingDetectionService, detection candidates and DocumentEncodingController contracts.

### 3.6 metadata — newline and source fidelity [P2]

Package: `metadata`

| File | State | Responsibility / contract |
|---|---|---|
| `metadata/LineEndingKind.kt` | NEW | Internal LF/CRLF/CR value and serialization mapping. |
| `metadata/LineEndingTracker.kt` | NEW | Incremental CR/LF detection across chunk seams; dominant and mixed counts. |
| `metadata/LineEndingMap.kt` | NEW | Compact original per-line separator representation for exact mixed-EOL round trip; versioned and bounded. |
| `metadata/FinalNewlineMetadata.kt` | NEW | Whether original text ended with a line terminator and output policy. |
| `metadata/DocumentIoMetadataStore.kt` | NEW | Bind source charset, BOM, line endings, final newline, invalid byte spans and provider revision to DocumentId. |
| `metadata/InsertedLineEndingPolicy.kt` | NEW | Select separator for new lines without rewriting existing separators. |

Avoid storing one heavyweight object per line. Use compact runs/bitsets or sparse blocks and measure memory on million-line fixtures.

### 3.7 save — serialization and atomic persistence [P3]

Package: `save`

| File | State | Responsibility / contract |
|---|---|---|
| `save/DocumentSaveCoordinator.kt` | NEW | Implements lifecycle save/saveAs; capture exact snapshot/version and coordinate destination transaction. |
| `save/StreamingDocumentSaver.kt` | NEW | Bounded snapshot reads → encoder → output handle; never flatten full document. |
| `save/DocumentSerializationPlan.kt` | NEW | Immutable output charset/BOM/EOL/final-newline/whitespace and invalid-byte policies. |
| `save/DocumentOutputCommitter.kt` | NEW | Prepare, flush/sync, atomic commit/replace, abort and cleanup. |
| `save/AtomicFileOutputHandle.kt` | NEW | File temp sibling implementation; same-filesystem atomic move where supported. |
| `save/SaveVersionCheckpoint.kt` | NEW | Exact snapshot version/history identity captured for late-save dirty-state correctness. |
| `save/SaveConflictDetector.kt` | NEW | Compare provider revision before commit and return conflict without overwriting. |
| `save/SaveProgress.kt` | NEW | Snapshot bytes serialized, bytes written, stage and commit state. |

Output transformations must not mutate in-memory text or advance document version.

### 3.8 external — change observation and reload [P4]

Package: `external`

| File | State | Responsibility / contract |
|---|---|---|
| `external/ExternalDocumentChangeMonitor.kt` | NEW | Document-scoped observation using provider revision/mtime/size and optional fingerprint. |
| `external/ExternalChangeDebouncer.kt` | NEW | Coalesce noisy observations and bound hashing work. |
| `external/DocumentReloadCoordinator.kt` | NEW | Reload clean documents through a temporary load then atomic replacement. |
| `external/DocumentReloadConflictResolver.kt` | NEW | Dirty document conflict choices; never silently discard local changes. |
| `external/ExternalDocumentFingerprint.kt` | NEW | Bounded/incremental fingerprint with explicit algorithm and source revision binding. |

### 3.9 recovery — durable unsaved work [P5]

Package: `recovery`

| File | State | Responsibility / contract |
|---|---|---|
| `recovery/RecoveryRecord.kt` | NEW | Versioned journal record: document/source identity, base/result revision, sequence, transaction origin and payload. |
| `recovery/RecoveryJournalStore.kt` | NEW | Append/read/truncate/compact interface; single writer ordering and explicit durability contract. |
| `recovery/FileRecoveryJournalStore.kt` | NEW | Segmented append-only file implementation with bounded buffers and group commit. |
| `recovery/RecoveryJournalCodec.kt` | NEW | Stable binary framing, schema version, max record size and checksum. |
| `recovery/RecoveryJournalWriter.kt` | NEW | Bounded queue, serialized append, flush tiers, backpressure and failure propagation. |
| `recovery/RecoveryCheckpoint.kt` | NEW | Checkpoint metadata and exact document version/source base. |
| `recovery/RecoveryCheckpointStore.kt` | NEW | Stream checkpoint to temp, verify, sync and atomic replace. |
| `recovery/RecoveryCoordinator.kt` | NEW | Subscribe to committed transactions after commit; schedule journal/checkpoint and save cleanup. |
| `recovery/RecoveryIntegrityValidator.kt` | NEW | Validate header, checksum, sequence, revision chain and truncated tail. |
| `recovery/RecoveryReplayEngine.kt` | NEW | Deterministic expected-version transaction replay; stop at first invalid/unknown record. |
| `recovery/RecoveryRetentionManager.kt` | NEW | Journal/checkpoint/session quotas and safe compaction. |
| `recovery/RecoverySessionCatalog.kt` | NEW | Enumerate recoverable sessions with metadata and validation status. |
| `recovery/RecoveryConflictResolver.kt` | NEW | Resolve source changed since recovery base; no blind stale replay. |
| `recovery/RecoveryCleanupCoordinator.kt` | NEW | Remove journal only after exact saved version is durable. |

### 3.10 internal — shared bounded primitives [P0–P5]

Package: `internal`

| File | State | Responsibility / contract |
|---|---|---|
| `internal/IoBufferPool.kt` | NEW | Bounded reusable byte/char buffers; explicit lease and close. |
| `internal/BoundedInputReader.kt` | NEW | Correct short/zero read handling, byte accounting and cancellation checkpoints. |
| `internal/StreamCopyEngine.kt` | NEW | Backpressure-aware bounded copy; no hidden whole-stream buffering. |
| `internal/ChecksumEngine.kt` | NEW | Incremental checksum for journal/checkpoint validation. |
| `internal/IoDispatcher.kt` | NEW | Injected dispatcher policy; no hardcoded global dispatcher in tests. |
| `internal/IoMetricsRecorder.kt` | NEW | Stage timing, byte counters, allocation/budget observations and redacted diagnostics. |

Internal helpers are not public editor-api.

## 4. Test source map

Test package mirrors production package. Test sources are required alongside each phase.

### 4.1 Contract/provider tests [P0–P1]

- `api/DocumentProviderContractTest.kt`: capability semantics, identity, unsupported operations.
- `api/DocumentInputHandleLifecycleTest.kt`: ownership, close idempotency, read-after-close.
- `api/DocumentOutputHandleStateTest.kt`: NEW/WRITING/PREPARED/COMMITTED/ABORTED transitions.
- `provider/StorageProviderRegistryTest.kt`: routing, duplicate IDs, unsupported/ambiguous schemes.
- `provider/FileDocumentProviderTest.kt`: metadata, read/write, atomic move and failure.
- `provider/InMemoryDocumentProviderTest.kt`: short reads, permission revocation, disk-full simulation, revision changes.

### 4.2 Load and codec tests [P1–P2]

- `load/StreamingDocumentLoaderTest.kt`: empty/large file, short/zero reads, cancellation, builder backpressure.
- `load/DocumentOpenCoordinatorTest.kt`: open ownership, duplicate source, read-only, half-open cleanup.
- `load/PieceTreeDocumentBuilderTest.kt`: chunk boundary and document snapshot consistency.
- `encoding/EncodingProbeTest.kt`: BOM, ASCII ambiguity, strict UTF-8 and bounded sample.
- `encoding/TextDecoderPipelineTest.kt`: multibyte split across chunks, stateful charset, malformed/unmappable policy.
- `encoding/TextEncoderPipelineTest.kt`: encoder carry/flush, unmappable characters and byte counts.
- `encoding/BomCodecTest.kt`: UTF BOM detection/write and unsupported target.
- `encoding/LosslessByteSpanStoreTest.kt`: opaque byte preservation, budgets and retrieval.
- `metadata/LineEndingTrackerTest.kt`: LF/CRLF/CR and CR-at-chunk-end.
- `metadata/LineEndingRoundTripTest.kt`: mixed newline exact round trip.
- `metadata/FinalNewlineMetadataTest.kt`: empty/no-final-newline/one/multiple trailing terminators.

### 4.3 Save and external-change tests [P3–P4]

- `save/StreamingDocumentSaverTest.kt`: bounded output and no flattening.
- `save/DocumentSaveCoordinatorTest.kt`: exact snapshot version and late edits remain dirty.
- `save/AtomicFileOutputHandleTest.kt`: prepare/commit/abort and temporary cleanup.
- `save/AtomicSaveFailureTest.kt`: disk full, fsync failure, rename failure and cancellation.
- `save/SaveAsSourceIdentityTest.kt`: identity changes only after commit.
- `save/SaveConflictDetectorTest.kt`: external revision conflict and no overwrite.
- `external/ExternalDocumentChangeMonitorTest.kt`: revision, debounce, unavailable metadata and close.
- `external/DocumentReloadCoordinatorTest.kt`: clean reload atomicity and dirty conflict.
- `external/DocumentReloadConflictResolverTest.kt`: keep local/reload/compare/merge policy outcomes.

### 4.4 Recovery tests [P5]

- `recovery/RecoveryJournalCodecTest.kt`: framing, schema, length bounds and checksum.
- `recovery/RecoveryJournalWriterTest.kt`: ordering, queue bounds, group commit and failures.
- `recovery/RecoveryReplayEngineTest.kt`: deterministic replay and expected-version mismatch.
- `recovery/RecoveryIntegrityValidatorTest.kt`: corruption, missing sequence and truncated tail.
- `recovery/RecoveryCheckpointStoreTest.kt`: atomic checkpoint and failed-write cleanup.
- `recovery/RecoveryCrashFaultInjectionTest.kt`: crash at each append/checkpoint/commit boundary.
- `recovery/RecoveryRetentionManagerTest.kt`: quotas, safe compaction and active session protection.
- `recovery/RecoveryConflictResolverTest.kt`: source changed since base.
- `recovery/RecoveryLargeDocumentTest.kt`: 100 MiB checkpoint/replay without full materialization.

### 4.5 Cross-cutting acceptance and benchmarks [P6]

- `integration/DocumentIoRoundTripTest.kt`: byte-for-byte round trips for supported lossless inputs.
- `integration/DocumentIoLifecycleIntegrationTest.kt`: editor-api lifecycle + document-engine owner + provider integration.
- `integration/DocumentIoCancellationMatrixTest.kt`: cancel every stage and assert all resources close.
- `integration/DocumentIo100MiBTest.kt`: large-file load/save memory ceiling and correctness.
- `integration/DocumentIoMillionLinesTest.kt`: multi-million-line and long-line cases.
- `integration/DocumentIoSafDeviceTest.kt`: real SAF providers/API levels; instrumented tests only.
- `benchmark/DocumentOpenBenchmark.kt`: provider/sample/decode/tree-build phase metrics.
- `benchmark/DocumentSaveBenchmark.kt`: encode/write/commit phase metrics.
- `benchmark/RecoveryBenchmark.kt`: append/checkpoint/replay latency and memory.

Benchmarks must report environment and raw metrics; they do not become pass/fail thresholds until baselines are agreed.

## 5. Integration contracts with neighboring modules

| Module | Direction | Contract |
|---|---|---|
| `:editor-core:editor-api` | consumed by document-io | `DocumentLifecycleController`, `DocumentSource`, open/save options/results, `DocumentSnapshot`, `EditorDocument`, `DocumentSaveHandler`, encoding registry/detection/controller and large-document contracts. |
| `:editor-core:document-engine` | consumed by document-io | Piece Tree builder/storage factory and `PieceTreeEditorDocument` owner. Document I/O never manipulates Piece Tree internals directly. |
| `:editor-core:document-paging` | indirect | Document paging/window cache remains behind EditorDocument/LargeDocumentAccess. No duplicate page cache in document-io. |
| `:editor-core:editor-runtime` / Flow Event | producer/consumer integration | Recovery observes committed transaction notifications after successful commit and outside storage lock. It does not observe speculative UI edits. |
| host/project modules | caller | Supplies provider adapters, chooses UI policy, receives progress/errors/conflicts and owns opened document. |

## 6. Critical invariants

1. One external source open yields one logical document and one authoritative Piece Tree.
2. All public text offsets are UTF-8 Long offsets; source-file byte offsets and editor text offsets are distinct domains.
3. No unbounded full-file allocation on open, save, detection, recovery or external-change checks.
4. Every decoder/encoder preserves state across chunks and is finalized exactly once.
5. BOM, invalid bytes, mixed EOL and final newline are not silently discarded.
6. Atomic save guarantee is either provided or explicitly rejected.
7. Save marks only the exact serialized snapshot version.
8. Dirty reload never overwrites local edits without explicit policy/confirmation.
9. Recovery journal records only committed transactions, in version order.
10. Unknown/corrupt journal data stops replay; it is never skipped.
11. Cancellation closes all owned resources and propagates.
12. No provider/stream/snapshot has ambiguous or duplicate close ownership.

## 7. Delivery order and acceptance gates

| Phase | Files to implement first | Required evidence |
|---|---|---|
| P0 contracts | api/*, provider registry/router, in-memory provider, handle tests | contract + ownership + cancellation tests |
| P1 open | Android/file providers, load coordinator, loader, decoder, Piece Tree builder | charset fixtures, short-read tests, 100 MiB memory profile |
| P2 fidelity | BOM, line ending tracker/map, final newline, lossless spans | exact byte round-trip matrix |
| P3 save | encoder, saver, output handle/committer, save coordinator | failure injection, late-save version and atomicity tests |
| P4 external | monitor, fingerprint, reload/conflict resolver | dirty/clean conflict tests, no-overwrite evidence |
| P5 recovery | journal codec/store/writer, checkpoint, replay, integrity, retention | crash injection and deterministic replay |
| P6 hardening | metrics, integration and benchmark suites | exact-head Gradle, instrumentation, device and performance reports |

## 8. Gradle and package rules

- Keep all dependencies in Version Catalog; do not hardcode Kotlin/coroutines/test versions.
- Keep test-only provider and fault injection under `src/test`; do not ship them in production.
- Android instrumentation and JVM tests must use their supported test engines without JUnit Vintage mixing.
- Public contracts belong in editor-api. Do not create duplicate public API types in document-io.
- Keep package names under `com.zerostudio.idea.editor.document.io`; avoid introducing another `editorcore` naming family.
- New production files must be accompanied by focused tests in the same delivery slice.
- Do not create empty placeholders to make the map appear complete.
