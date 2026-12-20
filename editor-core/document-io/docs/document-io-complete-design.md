# Document I/O — Complete Functional and Runtime Design

Module: `:editor-core:document-io`  
Package: `com.zerostudio.idea.editor.document.io`  
Status: normative target design. Implementation and validation states are recorded separately in `document-io-source-file-map.md`.

## 1. Mission and boundaries

`document-io` owns external resource/provider access, stream ownership, streaming open/decode, encoding selection, BOM/EOL/final-newline fidelity, streaming save/Save As/export, external-change observation, reload orchestration, crash recovery, progress, cancellation and I/O metrics.

It does not own authoritative text, Piece Tree algorithms, document versions, undo/redo, cursor/selection, page cache/prefetch, syntax parsing, LSP, Compose/UI, file picker, project tree, cloud synchronization or merge UI.

- `editor-api`: DocumentSource, lifecycle options/results, EditorDocument, DocumentSnapshot, DocumentVersion and canonical coordinates.
- `document-engine`: sole authoritative Piece Tree and immutable snapshots.
- `document-paging`: resident page cache, eviction and prefetch; document-io must not add another cache.
- Host/editor runtime: source selection, tab de-duplication, user confirmation, conflict UI, merge and atomic reload integration.
- `document-io`: external byte resource lifecycle and conversion to/from the one logical document.

Allowed dependencies: editor-api, document-engine, coroutines; Android framework only behind `android/`. No dependency on Compose, editor-presentation, LSP, parser or feature modules. Public provider/codec contracts must not expose Context, ContentResolver, Uri, Cursor or FileDescriptor.

## 2. Canonical data and lifecycle contract

- Logical document offsets are 64-bit UTF-8 byte offsets. Piece Tree UTF-16 indexing remains internal to document-engine.
- Source file byte offsets are a separate domain and used only for diagnostics/provenance.
- Source byte length and decoded document UTF-8 byteLength are not interchangeable.
- DocumentVersion is an in-memory revision; provider revision/etag/mtime/fingerprint is an external resource token. Never conflate them.
- DocumentSnapshot is immutable and bound to one DocumentId + DocumentVersion. Snapshot reads remain bounded (editor-api default max read: 256 KiB).
- A page is a cache/window, never a document. One logical document may exceed resident page/cache budget.
- Display name/MIME are descriptive, never identity keys. URI normalization must not merge distinct resources.

Implement existing `DocumentLifecycleController`: open, save, saveAs, reload and checkExternalChanges. Do not duplicate editor-api DTOs. Cancellation propagates and is never wrapped as Failed. Failed/cancelled open publishes no document. Successful open transfers ownership to caller. Save serializes one immutable snapshot and marks only that exact version saved; later edits remain dirty. Save As changes source identity only after destination commit succeeds.

## 3. Functional scope and application scenarios

### 3.1 Providers and entry points

Resource types: local filesystem/app-private files; Android SAF documents including cloud-backed providers; ContentResolver resources from other apps/system; host/plugin schemes for remote workspace and virtual resources; in-memory provider for tests only.

Entry points: editor tabs, project tree, recent files, system picker, ACTION_VIEW/ACTION_EDIT, external Intent, import/copy, read-only preview and programmatic open.

Capabilities are independent: read, write, seek, known length, revision, watch, atomic replace, persistable grant and metadata query. Use tri-state supported/unsupported/unknown where absence of evidence matters. Provider identity and URI are stable keys; display name/MIME/extension are hints only.

### 3.2 Open/import

Pipeline: validate source → resolve exactly one provider → query metadata (unknown stays null) → acquire owned input handle and capture revision → read bounded sample (editor-api cap 1 MiB) → inspect BOM/charset evidence → combine explicit user/project hint and MIME without treating them as proof → choose automatic/user-confirmation/reject policy → incremental decode with carry → detect EOL/final newline → append bounded chunks to existing Piece Tree builder → attach source/read-only/encoding metadata → publish fully initialized document.

Never allocate a whole-file String first. On failure/cancellation close input and builder/storage and publish nothing.

Test empty/tiny files, no/misleading extension, binary-looking/NUL content, unknown length, short/zero reads, null stream, revoked permission, provider death, source mutation during open, huge single line, millions of lines, malformed sequences split across every chunk boundary, stateful charset and cancellation at every stage.

### 3.3 Encoding and malformed input

BOM-first recognition for UTF-8, UTF-16LE/BE and UTF-32LE/BE when codecs exist. Strict UTF-8 validation; ASCII-only bytes are not proof of UTF-8. Support pluggable statistical/provider/project/user detectors with evidence, confidence, support and lossless status. Probe is bounded; never scan whole file solely to guess charset.

Use incremental CharsetDecoder with state/carry, explicit EOF flush and truncated-tail detection. Distinguish malformed source bytes from unmappable Unicode. Diagnostics include source byte offset, charset and policy, never content.

Current supported policy: strict reject or explicit replacement with lossiness report. Opaque-byte preservation remains future work until editor-api/document-engine define how opaque spans coexist with UTF-8 offsets and editing. Output encoding changes preserve Unicode text. Source re-decode is destructive and must use atomic reload. No platform-default charset fallback or silent data loss.

### 3.4 BOM, EOL and final newline

BOM is metadata, not text. Preserve/add/remove only via explicit output policy; reject unsupported charset/BOM combinations.

Recognize LF, CRLF and CR, including CRLF split between chunks. Exact round-trip uses packed per-terminator map and distribution/dominant style; avoid one object per line. Newline insertion policy: previous-line, dominant or explicit style. If mixed preservation is disabled, normalize during output only.

Track original final-newline presence. Insert-final-newline and trim-trailing-whitespace are serialization-only transforms: they do not mutate Piece Tree, version, dirty state or undo/redo. Host edit-transaction integration must update EOL metadata after edits; document-io must not infer line identity after arbitrary edits.

### 3.5 Save, Save As and export

Scenarios: save original resource, Save As, export/copy read-only resource, transcode charset, change BOM/EOL, save during continued editing, provider without atomic replace, external revision conflict and permission change.

Pipeline: serialize save lifecycle per document → capture immutable snapshot + metadata/version → resolve serialization policy → preflight capability/permission/revision → stream bounded snapshot ranges through serializer/encoder → write sibling temp or provider transaction → flush/sync and commit → update saved version/source identity only after durable commit. Cancellation/failure aborts temp and preserves prior source identity.

`atomicReplace=true` is a hard guarantee. Unsupported means typed failure, not silent downgrade. Local file uses same-filesystem sibling temp, flush/fsync, atomic rename and parent directory sync where supported. Generic SAF ContentResolver does not guarantee atomic replacement; only provider-specific declared transaction capability may satisfy strict atomicity. Non-atomic export requires explicit caller opt-in. Never truncate target before serialization completes.

Compare provider revision first. Size/mtime are fallback signals only when available. Unknown stays unknown. Optional fingerprint is background/cancellable. Mismatch returns conflict and preserves external content. Saving version N does not mark N+1 clean.

### 3.6 External change and reload

Observation sources: Android ContentObserver, filesystem watch where available, polling fallback, explicit pre-save/pre-reload check and plugin/cloud provider notifications.

Observe revision/size/mtime/fingerprint → debounce while retaining final observation → compare last committed source checkpoint → emit typed change → stop monitor on close/revocation.

Clean document may be offered reload; automatic reload requires host policy. Dirty document is never overwritten automatically. Reload prepares and validates replacement off to the side, then host performs atomic Piece Tree replacement. Failure before swap leaves old document usable. Host choices: reload/discard, keep local, compare, save local copy or merge in a separate subsystem.

### 3.7 Crash recovery

Recovery is durable restoration, not undo/redo. Record only committed transactions after storage lock release. Do not create a second mutable document.

Scenarios: process kill/OS reclaim/crash; interrupted append/fsync/checkpoint/save; disk full/revoked permission; corrupted journal; multiple documents/sessions; source changed/deleted; older snapshot saved while newer edits remain; schema upgrade.

Frame: magic, schema, bounded length, type, sequence, document/source identity, base/result DocumentVersion, transaction identity/origin, edit payload/metadata and checksum. Replay strictly in sequence/version order. Unknown schema/type and corrupt tail fail closed; never skip forward.

One serialized writer per document; bounded queue; group commit tiers; explicit backpressure/degraded durability on saturation; no silent drop. Checkpoints stream immutable snapshot to temp, verify length/hash/metadata, then commit. Startup validates checkpoint and journal valid prefix before replay. Preserve bounded corrupt-tail evidence. Cleanup only after exact saved version is durable and ordered with later appends. Source revision mismatch requires explicit conflict resolution.

### 3.8 Diagnostics

Each operation carries operation ID, document ID, provider ID, stage, timing, byte counts, expected/observed revision, failure/cancellation category and optional source-byte offset. Never log document text, edit payload, credentials, raw permission tokens or sensitive URI query values.

Expose progress, provider capability/latency, open/decode/encode/commit durations, recovery queue depth, durable sequence, checkpoint bytes/hash/latency, failure counters, cancellation latency and p50/p95/p99 samples.

## 4. Runtime performance and memory

Objective: stable I/O for 100 MiB and multi-million-line text, including huge single-line files. This is a target, not a measured guarantee.

Separate budgets: provider buffers, decoder buffers/carry, builder chunks, authoritative Piece Tree, document-paging cache, encoder/output buffers, recovery queue, checkpoint and fingerprint buffers. No whole-file String/ByteArray/CharArray/line list or duplicate text model. Detection sample ≤1 MiB; snapshot read default 256 KiB; initial chunk candidate 64–256 KiB, tuned by device/provider benchmarks.

Source byte length and decoded UTF-8 byteLength are distinct. UTF-16 input may produce a different logical size. Buffer pools are bounded and leases released in finally.

Backpressure: loader reads next source chunk only after builder accepts current chunk. Saver requests next snapshot range only after encoder/output consumes current chunk. Recovery queue is bounded. Stateful codecs remain sequential. Provider I/O and codec work use injected non-main dispatchers. Cancellation checks between reads, codec batches, tree appends, snapshot reads, writes, sync/commit, checkpoint blocks and replay batches.

Pathological cases: huge single line (no line-sized buffer); millions of lines (64-bit counters and packed EOL map); unknown size (indeterminate total progress); slow cloud provider (backpressure/prompt cancellation/no unbounded prefetch); binary-looking resource (reject or explicit text policy); concurrent edit during save (snapshot consistency; newer version remains dirty).

Benchmarks: empty/1/10/100 MiB and optional 500 MiB; ASCII, UTF-8 multibyte, UTF-16LE/BE, mixed EOL, long line, millions of short lines and malformed samples; local, SAF and slow/short-read providers; cold/warm open, probe/decode/build, save, Save As, transcode, commit, external check, checkpoint and replay; cancellation, disk full, permission revoke, provider death, truncation and conflict.

Record p50/p95/p99, throughput, peak heap/RSS, allocation count/bytes, GC pause, buffer-pool high-water, I/O bytes, cancellation latency, recovery queue depth and durability lag. Numeric thresholds must come from representative low/mid/high Android devices; do not invent universal throughput claims.

## 5. State, concurrency and ownership

Open: CREATED → RESOLVING → PROBING → DECODING → BUILDING → PUBLISHING → OPENED; terminal REJECTED/FAILED/CANCELLED.

Output: NEW → WRITING → PREPARED → COMMITTED or ABORTED. No writes after terminal state; commit/abort idempotent; committed metadata stable.

Recovery writer: STARTING → ACCEPTING → DRAINING → CLOSED; failure terminal. Existing journal attach seeds sequence from journal tail.

Reload: OBSERVING → PREPARING_REPLACEMENT → VALIDATING → HOST_ATOMIC_SWAP → RELOADED; pre-swap failure leaves old document intact.

Open owns input/builder until publication. Snapshot acquirer closes snapshot; saver borrows it. Output handle owns stream/temp resource. Recovery writer owns journal serialization. Monitor is document-scoped. Callbacks run outside storage mutation lock. Per-document save/reload/Save As serialize while edits may continue during snapshot save. Close cancels child jobs and performs bounded cleanup. Fatal VM errors are rethrown after best-effort cleanup, not wrapped as ordinary failures.

## 6. Failure and security

Unsupported/ambiguous provider: typed rejection, no partial document. Permission revoked: typed failure, resource cleanup and recovery retained. Ambiguous charset: confirmation or reject. Malformed/truncated bytes: reject or explicit replacement. Disk full/short write: abort temp and preserve old target. Failed sync/rename: save fails and version remains dirty. Revision mismatch: conflict. Cancellation: propagate and clean up. Recovery checksum/sequence/version error: stop at first invalid and preserve evidence. Queue saturation: backpressure or degraded durability, never silent drop. Unknown schema: fail closed.

Treat URIs and metadata as untrusted. Validate lengths before allocation. Recovery files app-private by default. Never log content/tokens/credential-bearing URI values. SAF grants are least-privilege and released when unused. Cloud credentials remain host-owned.

## 7. Host integration matrix

| Scenario | document-io | Host/editor runtime |
|---|---|---|
| Open tab/tree/Intent | resolve, decode, build, return | source choice, tab reuse, progress/errors |
| Read-only preview | metadata and mutation policy | editing affordances |
| Output encoding | preview/apply serialization | settings/confirmation UI |
| Source re-decode | replacement preparation | destructive confirmation + atomic swap |
| Save/Save As | snapshot, encode, commit, conflict | destination/conflict UI |
| External change | detect/report | compare/reload/keep/merge |
| Crash recovery | scan/validate/replay | recovery chooser and decisions |
| Cloud/virtual resource | provider SPI | auth and sync policy |
| Large file | bounded I/O/telemetry | viewport/page rendering |
| Binary resource | reject or explicit text mode | separate binary/hex editor |

## 8. Acceptance test matrix

Provider: routing ambiguity, duplicate IDs, UNKNOWN capabilities, handle idempotence/races, metadata failure cleanup, short/zero reads, unknown length, read-only, permission revoke, Save As identity and concurrent edits.

Encoding: UTF-8/16/32 BOM/no-BOM, ASCII ambiguity, multibyte split at every boundary, stateful charset, malformed/truncated/unmappable policies, CRLF seam, LF/CRLF/CR/mixed, empty/final newline, whitespace serialization and supported byte-exact round-trip.

Save/external: write/flush/fsync/rename fault injection, strict atomic unsupported, non-atomic opt-in, revision changed before commit, source mutation during open/save, clean/dirty reload, host swap rejection and monitor close.

Recovery: torn frame, oversized length, unknown schema/type, checksum failure, duplicate/missing sequence, version gap, wrong identity, queue saturation, group commit, crash append/checkpoint/cleanup, hash mismatch, exact-version cleanup, changed-source conflict and retention bounds.

Performance: 100 MiB UTF-8/UTF-16, million lines, huge single line, heap/RSS, allocations/GC, slow provider, cancellation latency, p50/p95/p99 open/save/checkpoint/replay.

## 9. Delivery phases and exit gates

| Phase | Scope | Exit gate |
|---|---|---|
| P0 | provider contracts, handles, registry, lifecycle ownership | contract/race/cancellation tests |
| P1 | file/SAF providers, probe/decode, Piece Tree builder | fixtures + bounded 100 MiB load |
| P2 | BOM, EOL, final newline, malformed-byte policy | supported byte-exact round-trip |
| P3 | encoder, serializer, save/Save As, atomic commit | fault injection + exact-version dirty semantics |
| P4 | external monitor and atomic reload boundary | clean/dirty conflict and no-overwrite |
| P5 | journal/checkpoint/replay/integrity/retention | crash injection + deterministic valid-prefix replay |
| P6 | metrics, device/provider hardening, benchmarks | exact-head build/tests/device/perf evidence |
| P7 | host wiring and rollout | runtime integration, recovery UX, telemetry review |

Status vocabulary: SPEC, SOURCE, WIRED, BUILD, UNIT_TEST, INSTRUMENTED, DEVICE, PERF. File presence does not imply later gates.

## 10. Current implementation gaps

Development branch has a first source pass for provider routing, file/SAF adapters, streaming open/decode, encoding selection, BOM, packed EOL metadata, immutable-snapshot save, local atomic output, external monitoring, reload orchestration, recovery journal/checkpoints, metrics and tests.

Not verified: Gradle compile, unit tests, Android instrumentation, physical-device behavior or measured performance.

Known gaps: host atomic Piece Tree replacement for reload/re-decode; concrete checkpoint restore and application startup registration; provider watcher attachment; shared DocumentIoRuntime instance construction/injection across all components; inserted-EOL policy requires host edit integration; journal is one append-only file without segmented rotation evidence; generic SAF cannot guarantee atomic replace; build/test/device/performance gates remain unproven. Source re-decode, fingerprint fallback, periodic polling, startup inventory and host checkpoint callback contracts now have implementation paths.
