# Document Recovery

> Target subsystem of `:editor-core:document-io`. Recovery is specified here but is not implemented in the current main branch scaffold.

## 1. Purpose and boundary

Restore committed-but-unsaved document work after process death, OS termination, app crash, storage interruption or incomplete save. Recovery is durable persistence, not interactive undo/redo.

- Undo/redo remains owned by `EditorDocument.history` and document-engine.
- Recovery records only committed document transactions, never speculative UI edits.
- The authoritative text model remains the Piece Tree document.
- The journal stores replayable transaction data and metadata, not a second mutable document.
- Recovery is version-bound and must not overwrite a source that changed since the journal base without explicit conflict resolution.

## 2. Record contract

Each journal record contains:
- format magic and schema version;
- bounded encoded record length;
- stable document ID and source identity token;
- base document revision and resulting document revision;
- monotonically increasing per-document sequence;
- transaction ID, operation ID and edit origin where available;
- edit ranges and replacement payload in the canonical document coordinate domain;
- required encoding/BOM/EOL/final-newline metadata changes;
- checksum and optional flags for durability tier.

DocumentVersion and provider revision are different types and must never be conflated. A record is accepted only if its base revision matches the current replay revision and its result revision advances according to the journal protocol. Unknown schema versions and record types fail closed.

## 3. Journal lifecycle

1. Subscribe to committed transaction notifications after a document is opened.
2. Receive transaction records only after the document commit succeeds and after its storage lock has been released.
3. Serialize append operations per document in commit-version order.
4. Enqueue into a bounded writer queue; apply backpressure or surface a durability failure if the queue is saturated.
5. Append framed records with checksum. Group commits according to the configured durability policy.
6. On graceful close, drain the queue within a bounded timeout, flush/sync if supported, then close.
7. On cancellation or write failure, preserve the last known valid journal and report unsaved recovery durability state.

Do not flush every keystroke by default. Expose explicit durability tiers (for example balanced and strict) and measure their latency/energy tradeoffs.

## 4. Checkpoints

- Checkpoints bind to an exact DocumentId, DocumentVersion, source base revision and journal sequence.
- Stream the immutable snapshot to a temporary checkpoint; never flatten a 100 MiB document.
- Include metadata needed to reconstruct charset/BOM, mixed line endings, final newline, and opaque invalid-byte spans.
- Verify length/checksum before commit.
- Commit via atomic replacement where provider supports it; otherwise use a documented safe fallback with backup/manifest protocol.
- After checkpoint commit, retain only journal records required to advance from checkpoint revision.
- A checkpoint failure must not delete the previous valid checkpoint or journal.

## 5. Startup scan and replay

1. Enumerate recovery sessions from the catalog.
2. Validate header, schema, bounded lengths, checksums, sequence continuity and revision chain.
3. Locate the newest valid checkpoint.
4. Replay subsequent records deterministically through the document transaction boundary.
5. Stop at the first invalid, unknown or mismatched record. Preserve the remaining bytes for diagnosis/quarantine; never skip ahead.
6. Build the recovered document in an isolated owner and publish it only after the complete accepted prefix has replayed.
7. Report recovered-through revision and whether a corrupt/truncated tail remains.

A process crash can occur during any record or checkpoint write. The codec and store must distinguish a valid complete prefix from a torn tail.

## 6. Conflict policy

If the external source revision still matches the recovery base, replay may proceed automatically according to host policy.

If the source changed:
- preserve both source and recovery data;
- offer compare, keep source, restore recovery as a separate document, or merge;
- do not apply stale edits directly to the new source;
- do not delete the journal until the user resolves or explicitly discards it.

## 7. Retention and cleanup

Bound:
- journal bytes per document and globally;
- checkpoint count and bytes;
- number/age of stale recovery sessions;
- pending writer queue size;
- per-record and total replay work.

Retention must protect active sessions and the newest valid checkpoint. Cleanup after save is allowed only after the exact serialized document version is durably committed. A save of an older snapshot does not authorize deleting journal entries for newer edits.

## 8. Failure and security handling

Test disk full, permission revocation, provider death, checksum mismatch, partial write, interrupted fsync, atomic replace failure, duplicate records, missing sequence, version mismatch, unsupported future schema, and cancellation at every stage.

Do not log document content, raw replacement payload, credentials, permission tokens or sensitive URI query parameters. Recovery files should use app-private storage by default and platform encryption/access controls where available. Quarantine files must remain bounded and be eligible for explicit cleanup.

## 9. Required tests

See [document-io-source-file-map.md](document-io-source-file-map.md), section 4.4. Minimum required tests include codec bounds/checksum, ordered writer/backpressure, deterministic replay, corrupt-tail handling, checkpoint atomicity, crash fault injection, retention, changed-source conflict, and 100 MiB checkpoint/replay.

## 10. Implementation status

Current main has no production Kotlin/Java source or test source in `:editor-core:document-io`. This document is a specification only; no recovery guarantee is currently provided by this module.

## Implementation status on the document-io branch

The implementation branch contains:
- framed CRC32 recovery records and an append-only file journal;
- a bounded ordered writer with group commit and a queue-ordered exact-version cleanup command;
- streaming UTF-8 checkpoints with SHA-256 and a sidecar carrying source revision, charset/BOM, final-newline and packed line-ending metadata;
- integrity validation for sequence/version chains;
- checkpoint-backed full-replacement records;
- edit replay plus a host-supplied checkpoint restore boundary;
- retention selection and a file-backed session catalog.

**Not yet verified:** Gradle compilation, unit tests, crash/device tests, and measured durability latency. The journal is currently a single append-only file, not a segmented journal. The host must supply the checkpoint restore callback and checkpoint/session catalog wiring. When attaching `RecoveryCoordinator` to an existing journal, seed `initialSequence` from that journal's tail sequence; the default zero seed is only suitable for a new/cleared journal. Recovery cleanup is safe only when wired to the same `RecoveryJournalWriter`, which serializes cleanup with later append commands.


## Startup integrity and quarantine implementation

The current implementation exposes the last valid journal-frame byte offset for file-backed journals. Startup scanning can preserve the corrupt tail into a bounded app-private quarantine file before attempting to truncate the active journal to the last valid sequence. A failed quarantine or compaction does not erase the source journal. The scanner reports valid-prefix recoverability separately from checkpoint validity.

The journal writer now exposes accepted sequence, durable sequence, queue depth and degraded failure category. Queue saturation is surfaced as degraded durability; queued full-replacement snapshots are closed if the writer fails or is cancelled. The host must publish this state and attach the scanner/quarantine flow during application startup.
