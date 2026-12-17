# Editor Flow Event Production Implementation Roadmap

Status: production plan and source map published. Editor test-source planning/implementation is blocked until the entire production source map is implemented and reviewed.

## E0 — Boundary audit and plan completion
- [x] Read parent plan and Editor plan.
- [x] Inspect Core Event/Topic/Publisher/Subscriber/Envelope/Metadata.
- [x] Inspect Contracts stable identifiers.
- [x] Inspect editor-api DocumentVersion, UTF-8 byte ranges, EditTransaction, EditResult, snapshots, save/history and EditorSession state.
- [x] Inspect existing coarse EditorEventHub and prohibit duplicate hub.
- [x] Separate document revision, document sequence, Core event sequence, schema version and journal cursor.
- [x] Publish protocol, stream, integration and production source-map documents.
- [ ] Review all target files against Gradle module and dependency direction.

## E1 — Identity bridge and immutable protocol models
Implement DocumentRevision, DocumentSequence, StreamGeneration, transaction identity, Contracts ID mapper, byte-range/edit descriptors, payload budget and event topic contracts. Exit: no duplicate stable IDs; no Android editor-api dependency; UTF-8 byte offsets and revision semantics explicit.

## E2 — Authoritative commit bridge
Map only committed EditResult callbacks; correlate origin/operation/editor instance; validate monotonic version; emit one transaction record; integrate coarse EditorDomainEvent. Exit: no pre-commit publish, no full snapshot payload, no publish under storage lock.

## E3 — Bounded ordered document stream
Implement per-document sequencer, byte+count budget, consumer cursors, bounded dispatcher, explicit suspend/reject and close policy. Exit: per-generation order, no silent loss, slow consumer becomes explicitly behind, no global hot-path lock or unbounded queues.

## E4 — Consumer processor and recovery
Implement duplicate guard, continuity checks, atomic apply boundary, gap pause, snapshot lease/provider, revision validation and explicit OUT_OF_SYNC. Exit: no continuation after known gap; no stale snapshot accepted; all leases closed/transferred.

## E5 — Journal and replay
Implement append/replay/cursor/checkpoint/retention/integrity SPI and bounded in-memory journal. Storage adapter deferred until real owner exists. Exit: committed records only; cursor expiry explicit; no false durability claim.

## E6 — State and interaction bridges
Bridge document lifecycle/dirty/save and EditorSession state; add cursor/selection/composition/viewport contracts and instance-owned subscriptions. Exit: shared content revision, isolated view state, latest-state semantics.

## E7 — Rendering, language and intelligence
Add layout/render invalidation, generation gates, visible-range subscriptions, lexer/parser/highlight/semantic-token/diagnostic and completion/hover/code-action request contracts. Exit: stale outputs rejected; bounded visible work; cancellable replaceable queries only.

## E8 — Search, formatting, history, save and external adapters
Add search/replace/index invalidation, expected-revision formatting, undo/redo commit bridge, revision-specific save, external file reconciliation, DocumentProvider/FileWatcher adapter. Exit: mutation conflicts explicit; saving N does not mark N+1 clean; external changes pass through authoritative transactions.

## E9 — Production source-map closure
- [ ] Every target file implemented or deliberately removed with rationale.
- [ ] Every public API has real producer and consumer.
- [ ] No placeholder/demo/no-op code.
- [ ] Dependency/ownership audit complete.
- [ ] README and plans reflect exact source status.
- [ ] Only after this gate may Editor test-source planning/implementation begin.

## E10 — Test and verification phase (blocked)
No test files or test workflow sources are planned/created in this phase. This phase becomes eligible only after E9 and explicit review. Existing Core/Actions workflow repair may proceed independently and is not Editor test completion.



## E2/E3 Runtime integration status — 2026-12-15

- [x] Runtime owner creates the committed callback source before stream cursor sampling.
- [x] Runtime owner allocates a strictly newer StreamGeneration for replacement.
- [x] Runtime owner seeds and registers DocumentChangeStream and DocumentChangeDispatcher.
- [x] Runtime owner starts one adapter collector and owns producer teardown.
- [x] Runtime owner serializes open/replace/close/closeAll and Journal release.
- [ ] Durable Journal implementation and external payload retention.
- [ ] Snapshot provider/installer/rebaser wired to real consumer projections.
- [ ] Renderer, parser/LSP, search/index, save/history and file/provider consumers wired.
- [ ] Legacy coarse EditorEventHub call-site migration and deduplication audit.

E9 remains closed. Do not plan or add Editor test sources until all production responsibilities and the remaining source map are implemented and reviewed.



## E3/E4 compiler repair checkpoint — 2026-12-15

- [x] Replace the invalid Contracts SubscriptionId import with Editor-owned DocumentConsumerId.
- [x] Update stream and consumer registration identity types consistently.
- [x] Make DocumentResyncCoordinator's return value explicit across success, timeout and recovery failure.
- [ ] Verify the fixes on the exact PR HEAD through the existing production verification workflow.

This does not open E10. No Editor test source or test plan was added.


## Exact-head compile compatibility correction — 2026-12-15

The exact PR #644 workflow run **49445241008** (head `97792ceb9fc6e23f63b9d249075704e2a2e77479`) reached Kotlin compilation and failed because an existing `DefaultEditorFacadeTest.FakeDocument` implementation does not implement the newly added `EditorDocument.addCommittedTransactionListener` member. No test source was modified. The Editor API now supplies an explicit default implementation that throws `UnsupportedOperationException` for document owners that have not implemented committed-transaction notifications; production owners that support the Flow Event bridge must override it. This preserves source compatibility without silently returning a no-op subscription or claiming notification support. Re-run exact-head production verification before marking this correction complete. This is a compile-compatibility repair only; it does not open the Editor test-source gate.


## E4 — authoritative EditorDocument snapshot provider increment (2026-12-15)

- [x] Implement the Runtime-side provider over `EditorDocument.snapshot()`.
- [x] Bind each provider to one `StreamGeneration` and retire it with its producer session.
- [x] Derive snapshot sequence from the same committed-version mapping used by the producer bridge; reject stale snapshots below the requested revision/sequence floor.
- [x] Expose bounded UTF-8 byte-range reads through the Editor Flow `DocumentSnapshotLease` contract; do not materialize a full-document String.
- [ ] Implement projection-specific atomic snapshot installers and cursor rebasers for real renderer/parser/search consumers.
- [ ] Wire `DocumentResyncCoordinator` into live consumer handles and verify buffered-delta filtering after cursor rebase.

The provider closes only its immutable snapshot lease. It does not close `EditorDocument`; a snapshot acquired before provider retirement remains valid until that lease is closed. No Editor test source or test plan was added.


## E4 — Runtime consumer recovery orchestration increment (2026-12-15)

- [x] Add Runtime-owned consumer attach/session/close lifecycle outside the Kotlin/JVM protocol module.
- [x] Reject consumer attachment unless its initial snapshot cursor exactly matches the active stream head.
- [x] Attempt bounded Journal replay before snapshot recovery.
- [x] Gate snapshot installation against the live stream head; reject stale acquisitions and retry within explicit limits.
- [x] Rebase the active stream registration before resuming the collector.
- [ ] Implement concrete atomic appliers/installers for renderer, parser/LSP, search/index and other real projections.
- [ ] Implement durable Journal storage and external payload retention.
- [ ] Verify the new Runtime sources on exact PR HEAD without adding Editor test sources.

Status: source committed, exact-head compilation and integration unverified. E9 remains closed and E10 test-source planning/implementation remains prohibited.


## E5/E8 audit delta — 2026-12-15

- [x] Re-opened current Journal and payload resource interfaces; confirmed JournalStorageAdapter is an SPI and the in-memory implementation is explicitly VOLATILE.
- [x] Identified unresolved external payload retention/pinning as a lifecycle correctness gap, not just a documentation gap.
- [ ] Add concrete persistence integration only when tied to an existing Storage owner and atomic commit contract.
- [ ] Implement payload resource pin/unpin/eviction coordination with Journal retention and checkpoint lifecycle.
- [ ] Implement production projection adapters and actual Sora/DocumentProvider/FileWatcher producer paths; no synthetic adapters.
- [ ] Re-audit all target tree entries and implementation ledger; Editor test-source gate stays closed until full production-map closure.


## Production tranche D-Journal — durable journal and payload retention design (2026-12-15)

Status: **planned, not implemented**. This tranche closes the current E5 gap without opening E10.

### Required production source responsibilities
- Introduce a storage-backed journal implementation behind the existing `DocumentChangeJournal` SPI; retain `InMemoryDocumentChangeJournal` as VOLATILE fallback.
- Persist an append record only after validating document ID, stream generation, revision continuity, sequence continuity, payload byte budget and cursor exhaustion.
- Use a crash-consistent commit protocol: write bounded record bytes to a temporary segment, flush according to configured durability, atomically publish the segment/manifest, and recover only fully committed records.
- Persist stream-generation high-water metadata so a reopened stream cannot reuse a generation after process restart.
- Persist checkpoint descriptors and retention floor; reject replay when cursor has expired or generation differs, returning explicit snapshot-recovery outcomes.
- Define payload ownership/retention lease interfaces. Journal eviction must release retained payload handles only after the record is no longer replayable; do not retain mutable document snapshots or unbounded text.
- Enforce bounded segment count, retained byte budget, record size, checkpoint cadence, and deterministic close/recovery behavior. No silent truncation.

### Planned file map (source-first)
1. Storage codec and versioned record framing.
2. Journal storage configuration and validated limits.
3. Segment/manifest reader-writer with atomic publication.
4. Durable journal implementation of append/replay/cursor/checkpoint/retention.
5. Recovery scanner and integrity/error model.
6. Payload retention lease contract and storage-owner adapter.
7. Runtime journal factory integration and status/source-map updates.

### Exit criteria
- VOLATILE vs DURABLE is truthful and selected by concrete factory configuration.
- Corrupt/truncated/uncommitted tail handling is deterministic and surfaced.
- Append is all-or-nothing for a batch; cursor and generation monotonicity survive restart.
- Retention, expired cursor, payload unavailable, I/O failure and closed journal are explicit outcomes.
- Runtime teardown releases journal and payload leases in ownership order.
- Every source file has a real caller/owner; no demo/no-op adapter.

Editor test source planning remains prohibited until the complete production source map (including projection installers, actual renderer/parser/search/save consumers, and legacy call-site migration) is closed and reviewed.


## E5 payload retention implementation increment — 2026-12-15

- [x] Add an explicit journal payload-retention SPI that returns a closeable pin for an immutable payload reference.
- [x] Integrate optional payload pins into the bounded in-memory journal: acquire before accepting a transaction, roll back pins on rejection/cancellation, and release pins when retention evicts an entry or the journal closes.
- [x] Add an explicit PAYLOAD_UNAVAILABLE append rejection; payload-retention exceptions map to the existing storage-failure outcome.
- [ ] Implement the storage-owned payload-retention provider and durable Journal backend.
- [ ] Verify append/eviction/close behavior after the full production source map is closed; do not add Editor test sources before E9 review.

The in-memory journal remains VOLATILE. If no retention store is configured, its documented prior behavior remains unchanged and payload availability is still the responsibility of the external owner.


## Exact PR #644 Editor source count and payload retention update — 2026-12-15

- Current exact PR HEAD at this update: `b371bda79e198fc1798c60d7ab228e6df8fe09d3`.
- Editor Kotlin subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369`; `truncated=false`; 130 production Kotlin sources.
- Added `journal/ChangePayloadRetention.kt`; wired optional payload pin acquisition and deterministic release into `InMemoryDocumentChangeJournal`; added `PAYLOAD_UNAVAILABLE` append rejection.
- This closes only the in-memory payload-pin lifecycle contract. Durable storage-owner adapter, durable record codec/segments/recovery, and runtime durable factory remain open.
- E9 remains open. E10 test-source planning/implementation remains blocked.


### E5 dispatcher consistency follow-up — 2026-12-15

`DocumentChangeDispatcher` now places `PAYLOAD_UNAVAILABLE` in its committed-but-unjournaled rejection set. A payload retention failure therefore records the transaction as undelivered and moves the journal/stream relationship out of sync rather than publishing an event that cannot be replayed. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin files, not truncated).


### E5 close/replay lifecycle follow-up — 2026-12-15

Because closing the in-memory journal releases payload-retention leases, replay is now explicitly rejected after close (`JournalReplayResult.JournalClosed`). The replay coordinator converts this into a snapshot-required outcome (`JOURNAL_CLOSED`); cursorAt preserves metadata lookup only; replayAfter rejects with JournalClosed and checkpoint lookup returns null. This closes the pin-release/replay consistency gap. Current Editor subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin files, not truncated).


### Cursor metadata after close — clarification

The journal may still resolve a cursor from its retained in-memory metadata after close; this does not authorize replay. `replayAfter` is the authoritative closed-state gate and returns `JournalReplayResult.JournalClosed`, while checkpoint lookup returns null. This lets the replay coordinator distinguish a closed journal from an expired cursor and fall back to snapshot recovery without exposing unpinned payload entries. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).
