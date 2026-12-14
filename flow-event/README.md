## Current implementation status (2026-12-14)

The continuing implementation line is PR [#636](https://github.com/msmt2018/ZeroStudio/pull/636), branch `fix/flow-event-core-compilation`; PR #631 has already merged into main. Core remains the active module. The current PR adds publisher lifecycle protection, owner-local partition/sequence indexes, deterministic regression/stress tests and a scope-release JMH benchmark. The current PR head has no recorded exact-head CI result yet, and JMH/heap-retention measurements have not been collected. P0 legacy EventBus exhaustive audit remains open; Contracts and the remaining production modules must not be treated as implemented.

## Scope-owned lifecycle indexes (2026-12-14)

The in-memory bus maintains per-`ScopeId` reverse indexes for live partitions and retained sequence keys. `activePartitionCount(scopeId)` and `retainedSequenceCount(scopeId)` provide owner-local lifecycle diagnostics. `releaseScope(scopeId)` reclaims only that owner's sequence keys instead of scanning unrelated scopes. The canonical stream and sequence maps remain authoritative; reverse-index mutation is serialized by the bus lock. The implementation and five regression/stress tests are on PR [#636](https://github.com/msmt2018/ZeroStudio/pull/636) and await exact-head CI. No performance improvement is claimed before JMH and heap-retention measurements.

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
- `:flow-event:flow-event-android`: Android Lifecycle and Compose integration (subsequent phase).
- `:flow-event:flow-event-editor`: ordered document changes, version checks, and editor journal
  (subsequent phase).
- `:flow-event:flow-event-runtime`: domain assembly and hierarchical lifecycle management
  (subsequent phase).
- `:flow-event:flow-event-benchmark`: isolated JVM JMH microbenchmarks; never a normal application
  runtime dependency.
- Testing and diagnostics remain separate planned modules and are not application runtime dependencies.

The Core module owns the event primitives under active completion and acceptance. Contracts is
the first independent unimplemented module being designed in detail; its design/source map is
[FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md).
Android, Editor, Runtime, Testing, and Diagnostics are subsequent modules and must be designed and
implemented one at a time. Module registration (where present) is not evidence that production APIs
or acceptance tests are complete. No placeholder event classes or fake runtime implementations are
added merely to populate source sets.

The module dependency graph is intentionally acyclic:

```text
flow-event-core
  ├── flow-event-contracts
  │     ├── flow-event-editor
  │     └── flow-event-runtime
  └── flow-event-android
```

Contracts, Editor, and Runtime are Kotlin/JVM libraries. Android is an Android Library integrating
Lifecycle and Compose runtime APIs. Benchmark is registered as an isolated JVM module and depends on Core only for measurement; it is
not an application runtime dependency. Testing and diagnostics remain separate planned modules.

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
- Managed subscriptions created with `CoroutineStart.LAZY` remain uncollected until the returned
  `SubscriptionHandle.start()` succeeds. `start()` returns false for an already-started,
  completed, or cancelled subscription; default/non-lazy subscriptions start according to their
  configured coroutine start policy and do not require an explicit call.
- Event IDs are opaque event-instance identifiers, not secrets or authentication tokens.
  EventId, CorrelationId, CausationId and EventSequence are distinct identity types; sequence is
  partition-local ordering metadata and must not be used as a domain revision.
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

The P1 Core source map is maintained in [`DEVELOPMENT_PLAN.md`](./DEVELOPMENT_PLAN.md#7-源码地图). A source-map checkbox means the file exists, not that it has passed review or CI.

## Mainline status (2026-12-14)

Latest main HEAD at this review: 0ad73999b72cc0daddccd6ad1e3c84c434491bf8. PR #631 merged the
production Core lifecycle, scope routing, batch Registry API and benchmark infrastructure. The
exact-main Flow Event Modules Verification run 49131617202 completed successfully for this SHA.
Its workflow covers Core tests/checks, module compile/test tasks and benchmark fixture/classes;
the manual JMH matrix is gated behind workflow_dispatch and was not executed by that run.

- Core source and tests are implemented; publisher/collector lifecycle, bounded backpressure,
  scoped fan-out and Registry snapshot behavior have dedicated tests. Complete performance
  acceptance is still open: raw JMH JSON/GC results, long-duration heap retention and Android
  device measurements remain outstanding.
- activePublisherCount(scopeId) and publisher leases are being added to protect releaseScope from
  a stale Registry snapshot racing with final collector teardown. This revision must pass
  exact-head CI before being treated as accepted.
- Contracts, Android, Editor and Runtime Gradle projects are registered, but their production
  domain APIs are not yet implemented. Their module-specific source maps remain planning
  documents; do not infer implementation from Gradle registration.
- The P0 legacy EventBus audit is open. Old Greenrobot modules and real business call sites remain.
  Sora's internal EventManager, ChatAI's local SharedFlow, ViewModel UI effects and service-specific
  callback/Flow pipelines must be evaluated by ownership and semantics, not mechanically moved to
  a global bus.
- Do not begin bulk production caller migration until the P0 audit and Core acceptance gates are
  closed.



## Eight module plans and source maps

The complete design set is maintained as eight separate documents. These are design/source-map artifacts, not proof that the corresponding Gradle modules or APIs have been implemented:

1. [Core — event primitives and delivery semantics](./modules/FLOW_EVENT_CORE_MODULE_PLAN.md)
2. [Contracts — 18-domain business event/state contracts](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md)
3. [Android — Lifecycle, Compose and platform callback adapters](./modules/FLOW_EVENT_ANDROID_MODULE_PLAN.md)
4. [Editor — document deltas, revisions and Journal](./modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md)
5. [Runtime — Hub, Domain, Scope and subscription ownership](./modules/FLOW_EVENT_RUNTIME_MODULE_PLAN.md)
6. [Testing — deterministic fakes, virtual time and contract fixtures](./modules/FLOW_EVENT_TESTING_MODULE_PLAN.md)
7. [Benchmark — JMH, throughput, latency, allocation and stress](./modules/FLOW_EVENT_BENCHMARK_MODULE_PLAN.md)
8. [Diagnostics — tracing, topology, redaction and leak detection](./modules/FLOW_EVENT_DIAGNOSTICS_MODULE_PLAN.md)

The [development plan](./DEVELOPMENT_PLAN.md#15-八模块独立源码地图与开发计划索引2026-12-13) contains the 18-domain responsibility matrix, dependency rules, module collaboration flow, acceptance gates and criteria for considering an additional Gradle library. No ninth module or `flow-event-compat` is planned by default.


## Scope release benchmark

The Benchmark module contains `ScopeReleaseEventBusBenchmark`, a JMH SampleTime measurement of `releaseScope(targetScope)` with 1/8/32/128 unrelated retained scopes and 1/4/16 target sequence keys. Fixture creation is excluded from the measured method. Raw JMH output is still required; the source addition is not evidence of a performance gain.
