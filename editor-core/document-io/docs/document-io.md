# ZeroStudio Document I/O Architecture

> Status: architecture and implementation specification. Planned files are not implemented until source, integration, tests, and validation evidence exist.
> Scope: `:editor-core:document-io`; external byte resources ↔ one versioned logical editor document.

## 1. Mission and ownership

`document-io` owns resource access, streaming open/decode, encoding detection, metadata fidelity, streaming save/Save As, external-change observation, reload conflict orchestration, and crash-recovery persistence.

It does not own editing, cursor/selection, undo/redo, Piece Tree algorithms, document versions, page-cache eviction, syntax parsing, LSP, or UI. It consumes stable contracts from `:editor-core:editor-api` and constructs/uses the authoritative implementation in `:editor-core:document-engine`.

The module currently depends on `:editor-core:editor-api`, `:editor-core:document-engine`, and coroutines. Keep Android framework types out of public contracts and codec pipelines. Android-specific SAF/ContentResolver integration may use `Context` and `android.net.Uri` behind an adapter; core orchestration uses `DocumentSource`, provider IDs, and stream handles.

## 2. Dependency and ownership direction

```text
editor UI / runtime / project host
             |
             v
 editor-api lifecycle + encoding contracts
             ^
             |
      document-io orchestration
       |                 |
       v                 v
 document-engine    Android provider adapter
 (Piece Tree)       (SAF / ContentResolver)
```

- `document-engine` is the sole owner of Piece Tree storage and immutable text snapshots.
- `document-io` must not create a second text buffer or flatten the whole document.
- `document-paging` owns resident page cache and prefetch. I/O may feed a document builder but must not create a parallel page cache.
- UI chooses files and displays progress/conflicts; it does not decode or serialize files.
- Recovery journal is distinct from interactive undo/redo history.

## 3. Canonical document and byte model

1. External resources are byte streams in a source charset.
2. Logical editor text is Unicode text in one document with 64-bit global UTF-8 byte offsets, bound to `DocumentId` and `DocumentVersion`.
3. Piece Tree UTF-16 offsets are private to document-engine. Never treat UTF-16 offsets as UTF-8 byte offsets.
4. A page is a bounded cache/window, never a separate document.
5. Source charset and output charset are separate. Re-decode-source can change logical text; changing output encoding preserves current Unicode text.
6. BOM is metadata and is not inserted into logical text.
7. A save serializes one immutable snapshot version. Edits made during save remain dirty.
8. Source identity changes only after successful Save As commit.
9. Provider, stream, snapshot, temporary output and document ownership must be explicit and single-owner.

## 4. Functional scope and application scenarios

### 4.1 Open/import

Must support local files, SAF documents, ContentResolver resources, app-private files, memory/test providers, cloud-backed providers, read-only resources, virtual resources with unknown size, and plugin-supplied providers.

Entry scenarios include editor tabs, project tree, recent files, file picker, external Intent handoff, import, and programmatic open. Open de-duplication is host-controlled and uses normalized provider identity; display name and MIME type are never identity keys.

Pipeline:
1. Resolve provider by URI scheme/authority and declared capabilities.
2. Acquire input handle and immutable metadata observation.
3. Read bounded sample (respect existing `EncodingDetectionInput.MAX_SAMPLE_BYTES`, 1 MiB).
4. Detect BOM and candidate charsets. Confidence/evidence and automatic-selection policy remain separate.
5. Use explicit user/project hint where supplied. Ambiguous or unsafe detection requires confirmation; do not silently guess.
6. Decode incrementally, preserving decoder carry across buffer boundaries.
7. Feed bounded decoded chunks to document-engine's Piece Tree builder.
8. Attach source identity, source charset, BOM, line-ending metadata, final-newline state, read-only state, and provider revision.
9. Publish only a fully initialized document. On failure/cancellation close all owned resources and publish no half-open document.

Test empty files, huge files, no extension, unknown extension, binary-looking content, short reads, zero-byte reads, unknown length, permission revocation, and cancellation at every stage.

### 4.2 Encoding detection and decoding

- BOM-first detection for UTF-8/16/32 endianness where runtime codecs exist.
- Strict UTF-8 validation. ASCII-only bytes are compatible with many encodings and are not proof of UTF-8.
- Pluggable statistical/language/provider detectors; report evidence, confidence, support and losslessness independently.
- Bounded sampling only; never read an entire large file to guess its charset.
- Incremental `CharsetDecoder` with state/carry across chunk boundaries, including stateful encodings.
- Malformed and unmappable input policy is explicit: reject, replacement, or reversible opaque-byte preservation where supported.
- Never silently drop invalid bytes. Report counts/ranges and whether decode is lossless.
- Error context includes source byte offset, charset and policy; never log document contents.
- Cancellation propagates unchanged and closes input resources.

### 4.3 BOM, line endings and final newline

- Preserve LF, CRLF and CR; do not normalize on load.
- Track mixed line-ending distribution and, for exact round-trip, original per-line terminator metadata.
- Carry trailing CR across decode chunks until the next character determines CRLF.
- New-line insertion policy is explicit: nearest neighbor, dominant style, or configured style.
- Preserve original final-newline state.
- Save-only transforms such as insert-final-newline and trim-trailing-whitespace must not mutate the in-memory document, increment its version, or affect undo/redo.
- BOM is preserved/added/removed only according to explicit save policy and target charset support.

### 4.4 Save and Save As

Scenarios include save to original provider, Save As to another URI/provider, export/transcode, read-only source copy, and concurrent edits during save.

Pipeline:
1. Capture an immutable snapshot and exact history/version checkpoint atomically.
2. Resolve output charset/BOM/EOL/final-newline/whitespace and malformed/unmappable policy.
3. Stream bounded snapshot windows through an incremental encoder.
4. Write to temporary sibling or provider transaction.
5. Flush and sync when supported; commit/atomic replace.
6. Update source identity and saved checkpoint only after durable commit.
7. Clean temporary output on cancellation/failure.

If atomic replacement is requested but unsupported, fail explicitly. Never silently weaken the guarantee. Conflict must not overwrite external changes. A late save completion marks only the exact snapshot version written; newer edits remain dirty.

### 4.5 External changes and reload

Observe provider revision, modification time, size and optional bounded fingerprint. Missing provider metadata remains unknown; do not fabricate it. Debounce observations and do not hash huge files on the main thread.

- Clean document: host may offer reload.
- Dirty document: never replace memory automatically. Surface compare, keep local, explicitly discard local and reload, or merge choices.
- Reload decodes/builds a replacement state and publishes it atomically only after validation.
- Save As changes source identity only after destination commit.
- Monitoring is document/session scoped and stops on close.

### 4.6 Crash recovery

Recovery is durable restoration, not undo/redo.

- Append committed transactions after document commit and outside storage mutation locks.
- Bind each record to document ID, source identity, base/result revision, sequence, origin and transaction payload.
- Use versioned framing, bounded lengths, checksum and monotonic sequence.
- Use a serialized writer per journal with group commit and explicit durability tiers.
- Periodically stream checkpoints to temporary storage then atomically commit.
- Startup validates header, checksum, sequence, revision chain and truncated tail.
- Quarantine or truncate corrupt tail only after preserving diagnostic evidence; never replay beyond first invalid record.
- Unknown future record types fail closed and preserve journal.
- Replay is deterministic and version-checked.
- Remove/compact journal only after the exact saved version is durable.
- Enforce journal/checkpoint/session retention budgets.
- If source changed since recovery base, require explicit conflict resolution; never blindly replay stale edits.

## 5. Runtime performance and memory contract

Target: stable editing and I/O for 100 MiB and multi-million-line documents. This is a target requiring measurement, not a pre-certified result.

### Memory and allocation

- No whole-file `String`, `ByteArray` or `CharArray` during open/save.
- Detection sample ≤ 1 MiB per existing API contract.
- Reuse fixed byte/char buffers. Initial proposed chunk range: 64–256 KiB; tune from device benchmarks.
- Decoder carry is bounded by codec state, not file size.
- Recovery appends bounded transaction records; checkpoints stream snapshots.
- Track separate budgets for codec buffers, Piece Tree retained text, page cache, recovery queue and provider buffers.
- Opaque invalid-byte retention requires explicit budget and spill/sidecar strategy; no unbounded in-memory retention.
- Avoid per-character object creation and repeated line-wide scans.

### Throughput, cancellation and backpressure

- All blocking provider and codec work runs on injected I/O dispatcher, never main.
- Check cancellation between reads, codec batches, tree appends, saves, checkpoints and replay batches.
- Stateful encoders/decoders remain sequential.
- Loader backpressure prevents reading the next source chunk before the builder accepts the current chunk.
- Recovery queue is bounded. Overflow must surface durability failure or apply an explicit pause/admission policy; never silently drop records.
- Save streams from immutable snapshot with bounded output buffers.
- Handle short/zero reads, disk full, revoked permission, provider death, failed fsync, failed atomic commit and cancellation.
- Do not fsync every keystroke. Use configurable group-commit durability tiers.
- External fingerprints are metadata-first/incremental; full hashing is background and cancellable.

### Instrumentation and acceptance

Measure provider open, sample, detection, decode, Piece Tree append/build, encode, write, fsync/commit, external scan, recovery append/checkpoint/replay separately.

Benchmark 100 MiB ASCII, UTF-8 multibyte, UTF-16, mixed-EOL, multi-million-line and multi-megabyte single-line fixtures on low/mid/high Android devices. Record median and p95/p99 latency, peak heap/RSS, allocation count, GC pause, I/O bytes, cache/reservation bytes and cancellation latency. Include cold/warm open, Save As/transcode, provider failure, and recovery crash cases. Establish numeric budgets from baselines; do not invent universal throughput promises.

## 6. Error and observability model

Expected outcomes should be typed: unsupported provider, permission denied, ambiguous encoding, invalid bytes, unmappable text, read-only, external conflict, atomic replace unsupported, recovery corruption and recovery conflict. Unexpected operational failures may carry causes. Cancellation must propagate, never become a normal Failed result.

Diagnostics include operation ID, document ID, provider ID, stage, byte offset if applicable, expected/current revision and cause category. Never log file content, credential, raw permission token or sensitive URI query.

## 7. Concurrency and lifecycle invariants

- Lifecycle transitions serialize per document; ordinary edits may continue during save I/O.
- Each operation has a cancellation token/job and explicit state.
- Successful Open transfers document ownership to caller; failed/cancelled Open transfers nothing.
- Snapshot is closed by its acquiring owner in `finally`.
- Input handle owns its input stream. Pipeline stages borrow it unless transfer is explicit.
- Output handle state: NEW → WRITING → PREPARED → COMMITTED or ABORTED. Commit/abort are idempotent terminal operations.
- One serialized recovery writer per document; append order follows committed version.
- Publish post-commit events outside document storage lock.
- Close cancels children, waits bounded cleanup, aborts temporary output, closes handles and releases provider references.

## 8. Explicit non-goals

No second document model, second undo/redo stack, full-file flattening API, silent encoding conversion, silent EOL normalization, silent invalid-byte replacement, Android types in public contracts, Compose/file-picker UI, parser/LSP implementation, automatic destructive reload, or replay that skips corrupt/unknown records.

## 9. Implementation phases

| Phase | Deliverables | Exit gate |
|---|---|---|
| P0 | provider contracts, handles, registry, memory provider | ownership, capability, error and cancellation tests |
| P1 | file/SAF providers, streaming loader, decoder, Piece Tree builder bridge | byte/character fixtures, 100 MiB bounded-memory test |
| P2 | BOM, mixed EOL, final newline, malformed-byte fidelity | byte-exact round-trip and invalid-input tests |
| P3 | encoder, streaming saver, atomic save, Save As | fault injection, late-save dirty state, abort/commit tests |
| P4 | external change monitor and reload conflict resolver | clean/dirty conflict and no-overwrite tests |
| P5 | recovery journal, codec, checkpoint, replay, integrity and retention | crash injection, deterministic replay, corrupt-tail tests |
| P6 | metrics, benchmark suite, device/provider hardening | exact-head build, unit/instrumented/device/performance evidence |

Status vocabulary: SPEC, SOURCE, WIRED, BUILD, UNIT_TEST, INSTRUMENTED, DEVICE and PERF. A planned file is not complete merely because it appears in this design.

## 12. Current branch implementation status

The `design/document-io-complete-architecture` branch now contains production source for provider routing, filesystem and SAF adapters, streaming open/decode, encoding selection, BOM handling, packed EOL metadata, immutable-snapshot save, atomic filesystem output, external-change monitoring, reload orchestration, recovery journaling/checkpointing, and bounded metrics. A corresponding unit/instrumentation test source tree is present.

This is a **source implementation pass**, not a verified release. No Gradle compile, unit-test, Android instrumentation or physical-device performance result is claimed.

### Explicit integration boundaries

- The host supplies the atomic Piece Tree replacement callback for reload because editor-api does not currently expose a public atomic storage-replacement operation.
- Recovery full-replacement records are checkpoint-backed; replay delegates the actual Piece Tree restore to a host callback and validates the resulting DocumentVersion.
- Source re-decode now reopens original provider bytes, strictly decodes using the requested charset/BOM, and delegates replacement to the host atomic reload transaction.
- Malformed input supports strict rejection or replacement. Opaque-byte preservation primitives exist but are not wired because editor-api has no opaque decode policy.
- Successful streaming open stores an exact source SHA-256 fingerprint; the external monitor uses it as a fallback when provider revision/size/mtime cannot detect changes.
- Generic SAF output cannot promise atomic replacement. Requests requiring it fail rather than silently downgrade.
- DocumentIoRuntime centralizes read/write/codec dispatchers, bounded metrics and redacted traces. Loader, file provider, recovery stores and fingerprinting accept the shared runtime; host must inject one shared instance for cross-component aggregation.

See [document-io-complete-design.md](document-io-complete-design.md) and [document-io-source-file-map-complete.md](document-io-source-file-map-complete.md) for normative architecture, exact source/test paths and remaining gates.

The implementation branch additionally includes canonical provider identity normalization, conservative tri-state capability resolution, source-mutation detection during open, target-level save serialization, explicit atomic output preflight, external observer registration contracts, a recovery startup scanner, bounded corrupt-tail quarantine, accepted-versus-durable recovery state, and redacted tracing/host-health contracts. Source re-decode, periodic observation scheduling, trace/metrics aggregation, host atomic reload/recovery restoration, and device/performance validation remain explicit integration gates.
