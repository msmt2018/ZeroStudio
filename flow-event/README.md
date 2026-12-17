## Current implementation status (2026-12-15, PR #644)

The current implementation line is PR [#644](https://github.com/msmt2018/ZeroStudio/pull/644), branch `docs/flow-event-editor-mainline-audit`, audited head `8f267e8b7e12bcef2cbb345288957bf3fa9ab61c`. PR #639 and #640 are merged. PR #644 reconciled the Editor production Git Tree to 129 Kotlin files and added the authoritative committed-transaction bridge plus Runtime producer lifecycle orchestration. Flow Event Runtime has 43 production Kotlin files; its startup rollback transaction is wired into `IDEApplication` (SOURCE / INTEGRATION, not Accepted), and health monitoring currently consists only of payload-free on-demand snapshots. Exact-head production compilation remains unverified because the latest Actions set was cancelled/pending. Editor and Runtime test-source expansion remains gated on closure of all production source maps, plans and consumer integration responsibilities. No test or performance success is implied.

## Backpressure benchmark fixture

The shutdown/cancellation lifecycle fixture uses a zero-extra-buffer rendezvous partition: a gated first handler blocks the next publisher without relying on a guessed buffer occupancy. The benchmark measures release, close and caller-cancellation transitions, and validates publisher lease cleanup. Fixture correctness tests repeat cancellation and close cycles; this is not a JMH measurement result.

## Core error-boundary regression coverage (2026-12-14)

Dedicated Core tests cover SubscriberFailure payload-free construction and cancellation classification, EventDeliveryException stable identity/cause preservation, and EventErrorHandler callback exception/cancellation propagation. These tests await exact-head CI.

## Publisher lease regression coverage (2026-12-14)

Five focused Core test classes have been added to the source map: shutdown while a suspending publisher owns a lease, live-partition scope-release refusal, explicit sequence reclamation, immediate `tryPublish` lease cleanup on acceptance, and lease cleanup on `BUFFER_FULL`. These sources await exact-head CI; their presence is not a passing test claim. JMH and GC/heap-retention acceptance remain separate gates.

# ZeroStudio Flow Event

Flow Event is the typed, in-process event infrastructure planned for ZeroStudio. It is built on
Kotlin Coroutines and Flow; it does not replace repositories, database transactions, UI callbacks,
task execution, or IPC.

## Module boundaries

- `:flow-event:flow-event-core`: typed event contracts, metadata, scoped broadcast API, bounded
  in-memory implementation, StateFlow state stream, Channel work queue, stream factory, and
  subscription cancellation primitives.
- `:flow-event:flow-event-contracts`: business-domain event contracts (subsequent phase).
- `:flow-event:flow-event-android`: AndroidX Lifecycle callback Flow, lifecycle-scoped managed subscriptions, bounded callbackFlow/listener adapters, Main-thread dispatch, Activity/Fragment helpers and Compose lifecycle collection.
- `:flow-event:flow-event-editor` owns Editor protocol identities, bounded document delta streams, processors, recovery and Journal contracts.
- `:editor-core:editor-runtime` owns the concrete EditorDocument producer bridge and Runtime lifecycle orchestration; it does not duplicate document storage or EditorSession state.
- `:flow-event:flow-event-runtime`: Hub/Domain scope ownership, typed domain publication,
  subscription ownership, reverse-order resource leases, application startup rollback and
  payload-free on-demand health snapshots. Runtime recovery and monitoring acceptance remain incomplete.
- `:flow-event:flow-event-benchmark`: isolated JVM JMH microbenchmarks; never a normal application
  runtime dependency.
- Testing and diagnostics remain separate planned modules and are not application runtime dependencies.

Core's managed Flow subscription and Contracts' first-pass domain APIs are under acceptance. The
Runtime now has an in-progress Hub/Domain/SubscriptionGroup foundation with lifecycle tests; the
module's broader lifecycle, recovery, monitoring, and per-domain producer/consumer acceptance
remain incomplete. Contracts' source map and remaining event families are tracked in
[FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md). Android,
Editor, Testing, and Diagnostics remain subsequent implementation phases and are handled one
module at a time. Module registration or source presence is not evidence that production APIs or
acceptance tests are complete. No placeholder event classes or fake runtime implementations are
added merely to populate source sets.

The module dependency graph is intentionally acyclic:

```text
flow-event-core
  ├── flow-event-contracts
  │     ├── flow-event-editor
  │     └── flow-event-runtime
  └── flow-event-android
```

The active development branch includes `:flow-event:flow-event-core` and `:flow-event:flow-event-android` under `flow-event/`. Android adapters provide cold `Lifecycle.asEventFlow()` streams, lifecycle-state-scoped managed subscriptions, bounded callback bridges, idempotent listener teardown, Main-thread dispatch, Activity/Fragment/viewLifecycleOwner helpers and Compose lifecycle collectors. The module does not own an event bus or Android application state. Exact-head compilation and tests remain the completion gate.

Editor-domain `EditorDomainEvent` / `EditorEventBus` / `EditorEventHub` and the typed subscription facade live inside `:editor-core:editor-runtime`, which exports the Core dependency. The facade exposes document commit, text transaction, document-session, workspace/file resource and Android host lifecycle streams, including envelope-preserving and managed subscriptions. Android host callbacks are translated by the editor-runtime adapter without retaining Activity/Fragment/View/Context objects. Authoritative text transaction and file-provider/watch producers remain integration work; contracts, generic Runtime, testing utilities, benchmark and diagnostics remain future phases.

## Core delivery contract

- Topics are strongly typed. A topic ID is bound to both payload class and positive
  `schemaVersion` while any partition for that topic is active. Publish and tryPublish require
  `EventMetadata.schemaVersion` to match the topic. The schema registry is released with the
  final partition to avoid retaining plugin class loaders or dynamically created topic IDs.
- The legacy `ScopeId` publisher/subscriber API remains exact-scope only. `ScopedEventBus` supports `EXACT` and `SELF_AND_DESCENDANTS` matching through the registered `EventScope` ancestry; each topic/scope/match-mode partition has an independent bounded SharedFlow and sequence.
- Within one topic, a registered `ScopeId` must keep one stable scope type and parent identity. Conflicting event or subscription ancestry is rejected before dispatch callbacks run. Topology metadata is reference-counted and released with the final registration.
- A partition exists only while it has active collectors and is removed after the last collector
  leaves. Publishing with no active collectors does not allocate a partition. Registry dispatch
  may retain an older immutable snapshot, so the bus validates current partition identity before
  admitting a publisher lease.
- In-flight publisher leases are tracked per subscription ScopeId. releaseScope(scopeId) refuses
  sequence-state reclamation while that scope still has an upstream collection, publisher waiting
  for the partition mutex/backpressure, or live partition. activePublisherCount(scopeId) exposes
  that in-flight count for lifecycle diagnostics; it is not a delivery receipt.
- Collectors in one partition share one bounded buffer. Backpressure is shared, not isolated per
  collector.
- `SharedEventStream` is a reusable typed broadcast primitive with configurable replay and bounded
  extra capacity. Its admission results distinguish no-subscriber, accepted and buffer-full states.
  `StateEventStream` is a conflated latest-value state holder with atomic updates; it does not
  promise delivery of every intermediate value. `ChannelEventStream` is a bounded FIFO work queue:
  multiple collectors compete for elements, each element is handed to at most one collector, and
  close drains buffered work while cancel discards it. It is not a broadcast or durable queue.
  `EventStreamFactory` creates the three primitives without taking ownership of their lifetimes.
- The initial implementation uses suspending backpressure only. Lossy overflow modes are not
  silently exposed.
- `publish` may suspend while the shared buffer is full. `tryPublish` never suspends.
- `Accepted` reports stream admission and the active collector count at admission time. It is not
  an acknowledgement that handlers completed processing.
- Bus events are ephemeral: no persistence, per-consumer acknowledgement, or retry is implied. The reusable `SharedEventStream` may be configured with in-memory replay; this is not durable delivery.
- Cancelling a collection releases its registration. `SubscriptionHandle.close()` requests
  cancellation; `cancelAndJoin()` waits for upstream cleanup. Closing the bus completes active
  upstream collections without cancelling caller-owned collection jobs.
- Event IDs are correlation identifiers, not secrets or authentication tokens. In the audited main source tree, `EventId` and `EventSequence` are each declared once in `model/EventIdentity.kt`; the source map reflects that canonical location. Earlier CI duplicate-declaration reports remain historical evidence and must be checked against the exact current build.
- `subscribeIn` gives each subscription a child `SupervisorJob`: an uncaught handler failure
  terminates that subscription, is reported to the inherited `CoroutineExceptionHandler`, and does
  not cancel the owner scope or sibling subscriptions. Direct `Flow.collect` calls retain normal
  Kotlin structured-concurrency exception propagation.
- Cancellation is never converted into a delivery result or swallowed by the bus. Publisher
  cancellation releases the partition publisher lock.

## Dependencies

Core is a Kotlin/JVM library. Its public API exposes Kotlin Coroutines Flow types and therefore
exports `kotlinx-coroutines-core` as an API dependency. Android, Compose, and business modules are
not dependencies of Core.

## Verification

Run:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check \\
  :flow-event:flow-event-benchmark:classes
```

## Implementation and verification status

The Core, Contracts, and Runtime source maps are maintained in [`DEVELOPMENT_PLAN.md`](./DEVELOPMENT_PLAN.md#7-源码地图) and their module plans. A source-map checkbox means the file exists, not that it has passed review or CI.

The current Runtime test command is:

```bash
./gradlew :flow-event:flow-event-runtime:test
```

It has not completed in the current environment: root plugin resolution fails for
`com.android.application:9.5.0` because `dl.google.com` cannot be resolved. This is a validation
blocker, not a passing test result.

## Mainline status (2026-12-12)

Latest main HEAD at documentation refresh: `c37d5a7af99b0a9f47a031bb46d8914cd07b8c2e`. The intervening main commit only changed the Editor source-map document; Flow Event source/config evidence below was checked at its parent `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`.

- P1 Core was merged to `main` by PR [#620](https://github.com/msmt2018/ZeroStudio/pull/620), merge commit `11438aaac1497f63c52409a4dac027c45144ad9e`. The later merge of PR #597 added a duplicate `:flow-event:flow-event-core` include in `settings.gradle.kts`; see the development plan.
- The mainline baseline contained 43 Core production Kotlin files and 20 Core test Kotlin files. This work branch adds the first Contracts API and its domain subscription test; Contracts is registered as a Kotlin/JVM module, but its exact-head tests have not run successfully. Android, Editor, Runtime, Testing, and Diagnostics still require their planned implementations and acceptance.
- Flow Event Core Verification #308 failed during `:flow-event:flow-event-core:compileKotlin`, before tests ran. Reported blockers: unresolved `onAwait` in `InMemoryEventBus.kt`, duplicate `EventId` declarations in `EventId.kt` / `EventIdentity.kt`, and duplicate `EventSequence` declarations in `EventSequence.kt` / `EventIdentity.kt`. The post-merge main push run #309 was cancelled. There is no successful current-main Core verification to report.
- The old Greenrobot EventBus modules and business call sites are still present. P0 audit is open; P1 is merged but not accepted. Do not migrate production callers until Core verification and P0 audit gates are closed.

Run the focused Core checks after the compile blockers are fixed:

```bash
./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check
```



## Android Lifecycle adapter

The Android module is an adapter over the existing Core; it does not create a second event bus.


### Current development branch additions

The ongoing editor/Flow Event integration branch extends the Android adapter beyond the base Lifecycle stream with callback registration adapters, main-thread dispatch, Activity/Fragment conveniences and Compose collection/effect helpers. It also adds editor-scoped typed subscriptions for committed document changes, session lifecycle, text transaction receipts, workspace/file-provider facts and Android host lifecycle events. These remain adapters over the same Core topic/scope/metadata contract; they do not create another event bus.

The in-memory Core bus also retains scoped sequence cursors across idle partition eviction and exposes explicit scope release plus bounded lifecycle diagnostics. This state is ephemeral and is cleared by explicit scope release or bus close; it is not a durable event journal.

The editor renderer now has a separate suspendable snapshot/layout preparation path. That work is part of `editor-core:editor-presentation`, not a Flow Event dependency: Flow Event transports invalidation facts, while the versioned document/layout snapshots remain authoritative.

- `Lifecycle.asEventFlow()` exposes immutable lifecycle signals as a cold Flow. Each collector registers one observer and removes it when collection ends. ON_ANY is omitted; ON_DESTROY is delivered before completion. If collection begins after the owner is already DESTROYED, the flow completes immediately; Lifecycle does not replay a historical ON_DESTROY callback to late observers, so no synthetic transition is emitted.
- `EventSubscriber.subscribeWhileAtLeast(...)` creates a managed subscription only while the lifecycle is at least the requested state. When the state drops, the handle is cancelled and joined.
- UI state collection in Compose should use the AndroidX Lifecycle Compose integration already provided by the platform; this module focuses on event/callback lifecycle semantics.

Verification target:

```bash
./gradlew :flow-event:flow-event-android:testDebugUnitTest :flow-event:flow-event-android:compileDebugKotlin
```


## Android adapter behavior

- Callback-based APIs use `callbackFlowFromListener` with a finite buffer and an idempotent `ListenerRegistration`. Since callback threads cannot suspend, a full buffer closes the Flow with `CallbackFlowOverflowException` rather than silently dropping events or allocating an unbounded queue.
- `subscribeWhileAtLeast` creates a managed Core subscription only during active lifecycle intervals and joins it on stop/destroy. `LifecycleSubscription.close()` is non-blocking; `cancelAndJoin()` waits for teardown. All lifecycle collection entry points reject `INITIALIZED` and `DESTROYED` as minimum active states before starting collection, matching AndroidX `repeatOnLifecycle` constraints.
- Compose helpers use AndroidX Lifecycle Compose collection semantics. They do not replay events emitted while stopped; use StateFlow for recoverable current state.
- `MainThreadEventDispatcher` provides thread affinity for short UI handlers only. It does not replace ordered delivery, backpressure, or durable acknowledgement.
- Fragment helpers distinguish Fragment lifecycle from `viewLifecycleOwner`; view-bound handlers should use the view-lifecycle variant.


## Android adapter behavior

The Benchmark module contains `ScopeReleaseEventBusBenchmark`, a JMH SampleTime measurement of `releaseScope(targetScope)` with 1/8/32/128 unrelated retained scopes and 1/4/16 target sequence keys. Fixture creation is excluded from the measured method. Raw JMH output is still required; the source addition is not evidence of a performance gain.


## Editor module implementation boundary (2026-12-15)

The Editor module is the ordered document-change protocol, not a duplicate generic EventBus and not a second editor document model. It reuses Contracts `DocumentId`/`ProjectId`; the current editor API owns canonical UTF-8 byte-offset `Long` ranges, immutable snapshots, atomic transactions, committed versions and session state. A thin integration adapter maps those values into Flow Event Editor contracts without making the Kotlin/JVM event module depend on the Android editor-api module.

The existing `:editor-core:editor-runtime` coarse event facade is an integration point to evolve, not a reason to create a second hub. Document changes are published only after the authoritative transaction commits. Required edit deltas use bounded ordered delivery and revision/sequence gap recovery; cursor/selection/viewport remain latest-state streams; queries may use latest-request cancellation; save results are revision-specific. An in-memory journal is not durable delivery.

See [Editor protocol](./modules/editor/EDITOR_EVENT_PROTOCOL.md), [stream and backpressure contract](./modules/editor/EDITOR_EVENT_STREAMS_AND_BACKPRESSURE.md), [integration map](./modules/editor/EDITOR_EVENT_INTEGRATION_MAP.md), [production source map ledger](./modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md), and [implementation roadmap](./modules/editor/EDITOR_EVENT_IMPLEMENTATION_ROADMAP.md). Editor test-source planning/implementation is deliberately gated until the complete production source map and production implementation plan are finished.


### Editor production implementation update

The first Editor protocol source slice is committed on PR #639: typed DocumentRevision/DocumentSequence/StreamGeneration/TransactionId, a Contracts identity mapper, canonical UTF-8 byte-range and immutable edit descriptors, payload references, commit origin, DocumentChange and its typed topic. These sources are committed but not compile-verified. No Editor tests have been added; the test-source gate remains closed until the production source map is complete.


E1 payload contract: inline replacement text is capped at 64 KiB UTF-8; larger content requires an immutable payload reference. The current implementation counts UTF-8 bytes without creating an intermediate ByteArray. This source change is not a benchmark result and remains compile-unverified.


Editor transaction mapping now includes an immutable committed-input boundary, validation/ordering helpers, aggregate payload budgets and bounded transaction batches. Each batch preserves committed transaction boundaries and checks document identity, stream generation, revision continuity and document sequence continuity. Large edit lists use an EDIT_BATCH resource reference instead of an unbounded inline collection. Sources are committed but not compile-verified; no Editor tests have been added.


Batch-bound refinement: DocumentChangeBatch now enforces aggregate limits of 256 committed transactions, 16,384 edit descriptors, 16,384 changed ranges and 256 KiB inline UTF-8 payload. Per-transaction limits remain independently enforced. These are explicit admission ceilings, not measured optimal capacities; production tuning remains a later benchmark decision.


The Editor protocol module does not contain platform adapters. EditorDocument and EditorSession integration belongs in `:editor-core:editor-runtime`; DocumentProvider/FileWatcher integration belongs to the file/workspace owner; Sora/IME callbacks belong to Android/Sora integration. This keeps the event protocol Kotlin/JVM-only and avoids a dependency on the Android editor-api library.


The Editor consumer processor now has an explicit per-consumer revision cursor, sequence/revision continuity validation, duplicate recognition and a serialized atomic-apply boundary. Gaps pause the consumer; projection failure/cancellation fails closed; only a validated snapshot cursor that covers the gap can resume processing. This source is committed but unverified, with no Editor tests added.


Editor recovery now uses bounded snapshot leases and reads, a correlated resync request/session, explicit timeout and failure outcomes, and revision/sequence/generation validation. The coordinator closes snapshot leases and only resumes a consumer after the snapshot installer returns the exact validated cursor. This source is committed but unverified; no Editor tests have been added.


Editor interaction and rendering contracts now cover cursor/multi-selection/viewport/scroll/IME composition, layout invalidation/results, render invalidation/results, render-generation gating and visible-range projection. Latest view state remains owned by EditorSession StateFlow; event facts are ephemeral. Render work is coalesced only within matching document/content/layout revisions, and stale frames are rejected. Sources are committed but unverified; no Editor tests have been added.


Editor language, search, history, save, formatting and file contracts are now represented by typed topics. Analysis results are request/revision-gated; search events do not expose query text; mutations are represented by committed transaction IDs; save operations are revision-specific and serialized; external file facts carry identity/revision metadata without file contents. Sources are committed but unverified; no Editor tests have been added.


All Editor event families now share generic typed scoped publisher/subscriber adapters over Core. Document content facts route through Document scope; cursor, selection, viewport and render facts route through EditorInstance scope. Managed subscriptions reuse Core SubscriptionHandle semantics; no second event bus is created.


Editor code-intelligence and structure topics now cover completion, hover, definition, references, code actions, folding, symbol outline, breadcrumbs and navigation history. Async outcomes are request/revision-tagged; applied code actions carry their committed transaction identity. Runtime retains ownership of pending request Jobs and cancellation.


The Editor L3 path now includes a bounded per-document SharedFlow stream with explicit backpressure, consumer cursor acknowledgements, lifecycle/registry management and snapshot cursor rebasing. Buffer capacity is bounded by both event count and maximum inline batch bytes. No-subscriber and backpressured commits are explicit outcomes; new collectors must start from a snapshot matching the current stream head.


The Editor L4 journal now has bounded retention, independent journal cursors, integrity metadata, replay pages, checkpoint contracts and an in-memory implementation. The in-memory journal is volatile, not durable. A durable storage adapter SPI is defined but not yet implemented. Configured dispatchers append before live publication and fail closed on journal divergence.

## Editor module branch status (2026-12-15)

The Editor Gradle project is registered on main, but its mainline module directory currently contains only the build script. Historical snapshot (superseded by PR #640 and PR #644): the earlier PR #639 branch contained the initial Editor production source tranche. PR #639 and PR #640 are now merged; PR #644 is the active Editor integration branch and currently carries 129 Editor protocol Kotlin sources plus Runtime-owned integration files.

Do not treat PR source presence as verified completion. The exact per-file inventory and remaining integration responsibilities are tracked in modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md and modules/editor/BRANCH_AUDIT_2026-12-15.md. Editor test-source planning and implementation remain deferred until the production source map and plan are fully implemented.
Journal replay is now integrated with the consumer processor: bounded pages are integrity-checked and applied in order, and replay is accepted only for a recoverable gap. The processor resumes only when it exactly matches the live stream head; expired/corrupt/incomplete journals require snapshot recovery. Pause the live collector during replay and create a fresh stream registration afterward.

Editor integration adapters now include committed transaction ingestion, bounded contiguous batching, lifecycle-owned stream collection, external file reconciliation, undo/redo commit publication, revision-specific save lifecycle publication and metadata revision tracking. Protocol capabilities expose actual stream/journal reliability and resource limits.


EditorStreamHandle also observes the stream state, not just delta messages. A committed-but-undelivered cursor advance triggers recovery even when no later event arrives. After snapshot recovery, buffered deltas already covered by the snapshot are filtered by the consumer cursor.


DocumentStreamRegistry supports explicit generation replacement: runtime owners retire old collector jobs, then install a new stream with a strictly newer StreamGeneration. Same-generation gap recovery and new-generation replacement remain separate paths.


Journal replay can begin directly from the consumer's last applied document revision/sequence. The journal resolves that position to its own cursor; expired positions require snapshot recovery.

Large transaction payloads use immutable references with mandatory SHA-256 digests. Consumers acquire bounded ChangePayloadStore leases, verify the complete payload and release leases; full document contents are never embedded in event messages. External payload quotas/retention are separate from journal record quotas.


The shared document stream has two independent memory limits: inline UTF-8 payload bytes and structural edit/range counts. The batcher flushes at either threshold; external payload references are bounded-read leases outside the SharedFlow buffer.


Editor Android integration now includes bounded callback ingestion for authoritative committed transactions and lifecycle-owned adapters for transaction ingestion and EditorSession state projection. The integration does not equate raw Sora ContentListener notifications with committed transactions. See `modules/editor/EDITOR_ANDROID_INTEGRATION_SOURCE_MAP.md` for ownership boundaries and remaining wiring responsibilities.


## Mainline audit checkpoint — 2026-12-15

PR #640 merged to `main` at `b167544a4b1ad455c397de64dcc17a0f67358f3f`. The Editor production module now has a Kotlin source tree; earlier documentation claiming an empty module is historical. Audit baseline is main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`.

The current source map and Editor module plan require a file-by-file reconciliation because their status sections were authored before/around the merge and may not match the current tree. The Editor test-source gate remains closed until production source map reconciliation, all production responsibilities, and integration ownership are complete. No exact-head CI success is asserted by this documentation update.


## Editor mainline audit — 2026-12-15

PR #640 is merged. The mainline Editor protocol module currently contains **140 Kotlin production source blobs** at base `d40762ae98356eecf7f81cf79d2f54a6780157fb`. The exact Git Tree inventory is maintained in `modules/editor/EDITOR_PRODUCTION_GIT_TREE_INVENTORY_2026-12-15.md`.

The source map's 129 implementation-ledger paths all exist in the current PR head. PR #644 removes 12 unreferenced legacy/duplicate paths from the 140-file main baseline and adds the Editor-owned DocumentConsumerId identity. The PR head therefore contains 129 production files matching the source map. File presence is not compile or integration verification. The Editor production integration gate remains open; do not add Editor test sources or test planning until the production tree, ownership map and implementation plan are fully reconciled and the real producer/consumer wiring is complete. Continue work on PR #644 branch `docs/flow-event-editor-mainline-audit`; this is an existing open Draft PR, so do not create a duplicate PR.


The editor-api/document-engine boundary exposes immutable committed transaction callbacks, including base-revision edits, post-commit changed ranges, origin and correlation identity. Undo/redo are explicit full-replacement records. The editor-runtime owner now maps these records into the Editor Flow stream, allocates generations and owns producer lifecycle. Snapshot recovery and consumer integration remain open.


The editor-runtime producer bridge now maps authoritative committed document callbacks into the bounded Editor Flow stream through `EditorDocumentCommittedTransactionSource` and `EditorDocumentFlowEventBinding`. It preserves UTF-8 byte-coordinate edits, uses bounded callback admission and makes overflow explicit. Full-replacement transitions require snapshot recovery. Runtime generation and stream lifecycle ownership are implemented; durable Journal/payload retention, resync integration and real consumers remain pending.


Editor runtime now provides a process-wide monotonic `DocumentStreamGenerationAllocator`. Stream replacement must allocate a generation newer than the active stream. Durable journal deployments must restore its high-water mark from persistent metadata after process restart; the default allocator alone is process-local.


## Editor Runtime producer lifecycle — 2026-12-15

PR #644 adds `EditorDocumentStreamRuntime` and its session/config/Journal-factory contracts in `:editor-core:editor-runtime`. It owns stream generation allocation, stream construction and registration, producer start/replace/close, and resource teardown. Durable Journal storage, payload retention, snapshot/resync consumer wiring and concrete Editor consumers remain incomplete. No Editor test sources were added; exact-head compilation is unverified.


## Editor consumer runtime

The Editor integration in `:editor-core:editor-runtime` now provides a managed consumer lifecycle alongside the producer lifecycle. A consumer attaches only from a projection cursor matching the active document stream head. The Runtime owns the collector registration and teardown, attempts bounded Journal replay before snapshot recovery, rejects stale snapshots against the live stream head, and rebases the active registration before collection resumes.

Projection owners remain responsible for their atomic `DocumentChangeApplier` and `DocumentSnapshotInstaller` implementations. This generic orchestration does not claim that renderer, parser/LSP, search, save/history or file-provider consumers are wired. Durable Journal storage and external payload retention remain pending. The new sources are unverified by exact-head CI; no Editor test sources or test plans were added.


### Consumer registration handoff safety

Consumer registrations are reserved before collection starts. If a committed edit lands before the collector attaches, the stream records a snapshot-required gap and does not claim the edit was delivered. The consumer then recovers through Journal replay or a version-matched snapshot and rebases its registration. Pending registrations are included in lifecycle cleanup. This behavior is implemented in the bounded document stream and remains subject to exact-head CI verification.


## Editor production follow-up audit (2026-12-15)

The active PR #644 Editor plan/source map was re-opened. The Journal storage contract is currently an SPI; the in-memory implementation is volatile and does not pin external payload resources. Payload store interfaces specify bounded reads and SHA-256 verification, while concrete retention coordination remains open. Concrete renderer/LSP/search/save projections and actual Sora/DocumentProvider/FileWatcher producers are still required. The Editor test-source gate remains closed; this audit entry is status synchronization only, not a build or implementation completion claim.


## Production source audit checkpoint — 2026-12-16 (PR #644)

Public event payload KDoc has been expanded across the 18 Contracts domain aggregate files. Domain-level integration and acceptance remain limited to the call-site evidence documented in the Contracts source map and plan. Runtime R8 remains source-integrated but unaccepted; R9 remains snapshot-only. Latest checked CI was not green; see `DEVELOPMENT_PLAN.md` for failure classification. No test-source work is introduced by this checkpoint.


## Runtime optional monitoring

Runtime supports an opt-in per-Hub `RuntimeEventObserver`. The built-in `EventMonitor` provides fixed-cardinality operation metrics, a fixed-bucket latency histogram, a bounded payload-free trace and drop counters. Configure it through `EventHubConfig(observer = EventMonitor(...))` or the `ApplicationEventRuntime(observer = ...)` constructor. The Hub owns the observer and closes it during shutdown; do not share an observer instance between Hubs.

Observations intentionally omit event payloads, scope instance IDs, correlation IDs and exception text. The observer is synchronous and must not perform blocking I/O or recursively publish into the same Hub. Monitoring remains optional and does not make Diagnostics a Runtime dependency. Periodic sampling and Core queue/backpressure export are not implemented by this increment.

### Snapshot consistency and immutable contract collections

The built-in `EventMonitor` serializes observation recording, snapshot reads and close. Snapshots returned by the monitor contain unmodifiable defensive copies for metric rows, trace observations and latency histogram arrays. This prevents callers from mutating retained monitor state and prevents a single snapshot from observing half of an admitted monitor update.

The Network `ConnectivityChanged` contract defensively copies its transport set at construction and exposes an unmodifiable set. The caller's original mutable set cannot change an already-published event. This does not imply that every Contracts domain is integrated or accepted; remaining contract invariants, scope mapping, rate/payload budgets, privacy and schema evolution remain review gates.


### Immutable Runtime snapshot value objects

Monitor, trace and latency snapshot models defensively copy every collection at construction, not only when produced by the built-in monitor. Their exposed lists are unmodifiable, and their source-level value surface (destructuring, `copy`, equality, hash code and string representation) is retained. The latency snapshot validates ordered non-negative bucket bounds, overflow-bucket shape and non-negative counts; trace snapshots validate retained-entry capacity. Exact-head compilation and binary API verification remain pending.

## PR #644 production increment — 2026-12-18

The current production tranche modifies 20 files: 375 additions and 49 deletions. Runtime monitoring now has coherent observation/snapshot/close serialization, intrinsically immutable metric/trace/latency snapshot value objects, histogram/trace/metric invariants, defensive Hub/Registry health lists and shorter Hub mutex scope during Domain health sampling. Contracts Network transport metadata is defensively immutable while retaining its source-level value API.

No tests or test plans were added because the production-first gate remains closed. The exact current PR head has no associated Actions run; compilation, binary API compatibility and runtime behavior are not claimed as verified. Runtime periodic sampling, Core aggregate diagnostics observation and allow-listed Diagnostics export are source-present; application composition-root wiring, operational retention/consent, sampling budget and exact-head verification remain open.

### Production hardening checkpoint — 2026-12-17

The PR branch now has 55 Runtime production Kotlin files. Runtime-owned Hub/resource/startup identifiers share bounded validation; startup rollback snapshots are Java-level unmodifiable. Monitoring snapshots enforce count, histogram and cross-snapshot consistency invariants. Contracts additionally validates that a platform network label is present only for a single reported transport. These changes remain SOURCE status until exact-head CI and downstream compatibility review; no test source was added.

### Periodic monitoring, Core queue observation and Diagnostics export

FlowEventHub.startPeriodicSampling owns one optional sampler in the Hub coroutine scope. Samples execute sequentially, use a caller-selected positive interval, isolate ordinary sampling failures and are cancelled/joined before Domain teardown. The sampler does not create a process-global scope. The caller callback should remain non-blocking and cancellation-cooperative.

CoreQueueObserverAdapter reads the existing InMemoryEventBus upstream-collector, active-partition, retained-sequence and per-scope in-flight-publisher counters. Scope IDs are supplied by the Runtime owner, bounded at construction and never included in the exported snapshot; publisher counts are aggregated with saturating arithmetic. These values are independent best-effort reads and must not drive admission, synchronization or delivery guarantees.

DiagnosticsEventExporter exports fixed-cardinality Runtime metric rows, latency histogram buckets, dropped-observation count and a process-local monotonic capture timestamp. It intentionally excludes trace entries (which may contain topic IDs), scope IDs, payloads, Throwable objects and exception messages. The sink is injected; Runtime does not depend on a Diagnostics implementation.

### Contracts schema baseline

All 18 aggregate domain topics now pin schemaVersion explicitly rather than relying on EventTopic's default. Seventeen domains explicitly pin version 1; NetworkTopics.events retains its existing version 2. Any incompatible payload change must update the topic schema deliberately and be reviewed against producer/consumer compatibility. This declaration baseline does not itself establish wire compatibility or prove all domains are integrated.

 
The Core observation boundary is an optional public Core capability (CoreEventBusDiagnostics), not a Runtime dependency on the Core internal implementation package. InMemoryEventBus implements that capability and returns CoreEventBusSnapshot aggregate counters. Other Core backends may implement the same contract; a backend without diagnostic counters need not claim the capability.


### Canonical Contracts schema registry

All 18 aggregate Topics now reference `contracts/common/ContractSchemaVersions.kt` rather than embedding numeric schema literals. The registry preserves the current baseline (17 domains at version 1; Network at version 2). It centralizes version ownership only; serialization, persisted-event migration, wire compatibility and producer/consumer integration remain separate capabilities and acceptance gates. No test source or test plan was added.


## Application diagnostics composition — 2026-12-18

R9 now has production source wiring from the Runtime Hub to the application composition root. Hilt provides a consent-aware observer, sampling policy, Diagnostics exporter, bounded in-memory sink and application controller. IDEApplication starts sampling only after the Application Domain and Settings/Connectivity bridges have passed startup readiness/commit.

- Consent defaults to **off**. EventMonitor is created lazily only after explicit consent.
- Sampling defaults to 60 seconds (minimum 30 seconds), with one-interval initial delay and at most 64 sampled scopes (hard maximum 256).
- Export contains fixed-cardinality metrics, latency buckets and aggregate Hub/Core counters only. It excludes trace/topic/scope identifiers, event payloads, Throwable data, paths and account identities.
- Retention is memory-only: at most 12 snapshots for one hour by default. No disk, database, log or network persistence is implemented.
- Revocation is serialized with in-flight export, then sampling is cancelled/joined and retained monitor/sink memory is cleared.

The Settings-facing `setExportConsent` API exists, but no user-facing Settings control calls it yet. `samplingDurationNanos` currently covers Core projection time, not sink latency. Exact-head build/API verification and target-device cost evidence remain open; this is SOURCE wiring, not R9 acceptance. No test source or test plan was added.
