## Scope-local sequence reclamation benchmark

`ScopeReleaseEventBusBenchmark.releaseOneScopeSequenceState` uses JMH SampleTime to measure only `InMemoryEventBus.releaseScope(targetScope)`. Trial setup retains one sequence key for each unrelated background scope (1/8/32/128); invocation setup creates 1/4/16 keys for the target scope outside the measured method. Invocation teardown verifies that target keys were removed and every unrelated scope's key remains. This isolates owner-local reclamation cost from coroutine scheduling and event delivery. Run the manual JMH workflow and compare raw JSON distributions before making performance claims; no benchmark result is currently claimed.

# Flow Event Core JVM Benchmarks

This module contains isolated JMH benchmarks for Core routing internals. It is deliberately
excluded from all application runtime dependency graphs.

## Current benchmark coverage

- `SubscriptionRegistryBenchmark.dispatchSnapshot`: immutable routing-snapshot traversal at
  1, 8, 32, and 128 registrations, including ancestor/descendant scope routing.
- `SubscriptionRegistryBenchmark.registerAndUnregister`: registration, immutable snapshot
  rebuild, and idempotent lease removal at the same registry sizes.
- `SubscriptionRegistryBenchmark.registerBatchAndUnregister`: validates and installs 1/8/32/128 prebuilt subscription specifications, publishes one routing snapshot, then removes the whole group with one replacement snapshot. Compare this with the single-registration method at the same registry sizes; the benchmark excludes specification construction from the measured operation.

- `ManagedSubscriptionLifecycleBenchmark.subscribeAndCancel`: creates and joins one managed
  subscription while 1, 8, 32, or 128 stable collectors remain active in the same partition.
  Every invocation waits for the upstream subscriber count to reach the expected value before
  cancellation, then verifies that cancellation restores the baseline before returning. This
  isolates subscription Job/handle/registry lifecycle overhead from event payload dispatch.

The module also contains end-to-end in-memory bus benchmarks:

- `InMemoryEventBusBenchmark.publishBatchAdmission`: batches 64 suspending publishes and measures bounded partition admission for 1, 8, and 32 independent collectors.
- `InMemoryEventBusBenchmark.publishBatchAndAwaitEveryCollector`: uses the same bounded topology but waits until every collector has received every event in the batch. This measures collector receipt, not completion of arbitrary application handler work.
- `ConcurrentPublishEventBusBenchmark.publishOneFromSharedPublisherPool`: shared JMH benchmark state with a single topic/scope partition and concurrent publisher threads. This measures publisher contention on the partition's serialized admission path while the configured 1/8/32 collectors consume the broadcast stream. Configure the worker count with `-PjmhThreads=1`, `-PjmhThreads=4`, or `-PjmhThreads=8`; the benchmark state is shared across those workers.
- `ScopedPartitionEventBusBenchmark.publishToEveryAncestorPartition`: publishes from the deepest node in a scope hierarchy while every ancestor owns an independent `SELF_AND_DESCENDANTS` partition. Parameters cover hierarchy depth 1/4/8 and 1/4 collectors per partition; each invocation waits for every collector receipt, preventing an admission-only run from accumulating unbounded outstanding work.
- `EventBusLatencyBenchmark.publishOneAndAwaitEveryCollector`: JMH `SampleTime` mode, one event per sample, waiting for every configured collector to receive it. The resulting sample distribution reports latency percentiles and is distinct from throughput-mode measurements.
- `BackpressureLifecycleBenchmark.releaseSlowConsumerAndResumePublisher`, `closeBusAndUnblockPublisher`, and `cancelPublisherAndReleaseEmitter`: JMH `SampleTime` measurements over a deterministically saturated zero-extra-buffer rendezvous partition. Invocation setup gates the first downstream handler, uses non-suspending `tryPublish` until the bus reports `BUFFER_FULL`, then starts the measured suspending publisher undispatched and verifies `PUBLISH_IN_PROGRESS` before timing consumer release, bus shutdown, or caller cancellation. No fixed event count is assumed for the SharedFlow/channelFlow in-flight stages. Each invocation gets a fresh bus and tears down its coroutine ownership tree. JUnit fixture tests exercise both release and close paths in the module verification workflow For the release path, the fixture records the IDs of all accepted setup/probe events plus the blocked publisher event; it requires the collector receipt-ID set to contain every admitted ID and the receipt count to equal the set size, detecting both missing and duplicate receipts. If the bounded wait expires, the assertion reports missing IDs and observed/expected receipt totals.
- The Java JMH entry points delegate coroutine lifecycle and suspend operations to Kotlin support classes. JMH annotations remain on Java classes so the standard JMH annotation processor generates benchmark metadata without a Kotlin annotation-processing plugin.

These measurements include event metadata/identity creation and coroutine bridging through `runBlocking` per batch. The admission benchmark stops at publish acceptance; the receipt benchmark includes fan-out scheduling and receipt polling. They do not measure Android scheduling or device performance. No performance improvement is claimed until reproducible raw results are collected and compared.

## Run

Use a JDK 17+ environment matching the repository's Gradle toolchain:

```bash
./gradlew :flow-event:flow-event-benchmark:jmh
```

The task runs JMH with the GC profiler. JMH prints throughput and allocation/GC measurements. The default worker count is one; set `-PjmhThreads=N` to configure concurrent publisher workers, for example:

```bash
./gradlew :flow-event:flow-event-benchmark:jmh -PjmhThreads=4
```

Run the shared-state contention benchmark separately at 1, 4, and 8 workers for a comparable scaling curve. The single-threaded per-thread benchmarks remain useful for baseline admission/fan-out cost.
The dedicated event latency entry point uses sample-time mode and measures end-to-end collector receipt. The backpressure lifecycle entry point measures the time from releasing a deliberately stalled handler until the blocked publisher completes, and the time from closing a saturated bus until that publisher observes CLOSED, and caller cancellation until the publisher plus its bus-owned suspended emitter terminate. The fixture accounts for SharedFlow and the rendezvous channelFlow forwarding hand-off without assuming a fixed number of in-flight events: it gates the first downstream handler, uses non-suspending `tryPublish` until the bus reports `BUFFER_FULL`, then measures the next suspending publisher. Invocation fixture construction is excluded from the measured operation; these samples include coroutine resumption/scheduling and are not pure internal instruction timings. Neither benchmark measures arbitrary application handler completion beyond the explicit test handler.

For reproducible comparisons, record the commit SHA, JDK vendor/version, VM flags, CPU model,
operating system, JMH warmup/measurement/fork settings, and raw JSON output. Do not compare results
collected under different runtime or machine configurations as if they were directly equivalent.

The `Flow Event Modules Verification` workflow also exposes a manual benchmark run. Dispatch it
against the branch under test to execute the JMH suite with 1, 4, and 8 worker threads. Each matrix
job uploads `flow-event-jmh.json` (including the GC profiler metrics) and an environment record
containing the commit, JDK version and CPU information. The normal push/pull-request verification
does not run the longer JMH measurement matrix.

## Extension criteria

The suite covers shared-state multi-publisher contention on one exact-scope partition, multi-partition ancestor fan-out, deterministic slow-consumer backpressure release/close/cancellation, and concurrent publishers across multiple independently buffered ancestor partitions. `PartitionLifecycleEventBusBenchmark.createPublishAndReleasePartition` adds registry-scale lifecycle churn at 1/8/32/128 simultaneously registered stable partitions. Each measured operation creates an ephemeral exact-scope partition, waits for its event receipt, cancels its collector, verifies active partition/upstream counts return to baseline, and explicitly releases the retained sequence counter. This measures registration/lifecycle overhead under registry scale; it is not a heap-retention measurement. The source suite compiles in CI, but no JMH performance results have yet been collected. Keep all benchmark-only dependencies out of `:flow-event:flow-event-core` and app modules.


## Multi-partition concurrent publisher coverage

- `MultiPartitionConcurrentPublishEventBusBenchmark.publishOneFromSharedPublisherPoolToEveryPartition` shares one bus across JMH worker threads. Each worker publishes from the leaf of a 1/4/8-level EventScope hierarchy; every ancestor owns an independent `SELF_AND_DESCENDANTS` partition with 1 or 4 collectors.
- Every operation waits for the exact event's receipt barrier to reach all collectors in all matching partitions. The barrier is registered before publication and removed only after all receipts arrive, so concurrent completion order cannot make a missing event look delivered. The JMH path does not retain event IDs after receipt.
- Run comparable publisher scaling curves with `-PjmhThreads=1`, `-PjmhThreads=4`, and `-PjmhThreads=8`. Record the hierarchy and collector parameters together with the worker count.
- `MultiPartitionConcurrentPublishBenchmarkSupportTest` runs four concurrent publishers across several hierarchy/collector configurations and verifies the exact event-ID set independently at every collector. This is a correctness test, not a substitute for JMH performance measurements.

The benchmark suite now covers concurrent publishers over both one shared partition and multiple independently buffered ancestor partitions. Remaining gaps are partition-count/registration-scale expansion and long-duration allocation/heap-retention profiling. The new benchmark has not been run for raw performance measurements; no throughput or latency improvement is claimed.


## Partition-scale lifecycle coverage

- `PartitionLifecycleEventBusBenchmark.createPublishAndReleasePartition` uses thread-scoped JMH state so each worker owns an independent bus and coroutine tree.
- The `backgroundPartitionCount` parameter covers 1, 8, 32, and 128 live exact-scope partitions. Each measured operation creates one ephemeral partition, receives one uniquely identified event, cancels and joins the collector, waits for active partition/upstream counts to return to the stable baseline, then calls `releaseScope` to reclaim its retained sequence state.
- `PartitionLifecycleBenchmarkSupportTest` repeats the lifecycle at 1, 32, and 128 stable partitions and checks that each cycle returns to the baseline. The test is a deterministic lifecycle/counter regression check, not a substitute for long-duration heap profiling.
- The benchmark deliberately distinguishes registry/lifecycle churn from heap-retention evidence. Long-duration allocation/heap-retention profiling and Android device measurements remain open; do not claim memory stability or performance improvement until raw profiler output is collected.


## Batch subscription lifecycle coverage

`SubscriptionRegistry.registerAll` is intended for lifecycle owners that activate many subscriptions together, such as a plugin or Runtime Domain. The API validates every topic/scope topology before mutating registry state, then publishes one immutable routing snapshot. `SubscriptionRegistrationGroup.close` removes the entire group under one writer-lock acquisition and publishes one replacement snapshot. `SubscriptionRegistryBatchTest` verifies all-or-nothing validation, stable dispatch order, 1,024-entry visibility, and idempotent teardown. The JMH batch method reuses specifications prepared in trial setup and measures only registry registration/removal work. No speedup is claimed until the same environment's single-entry and batch-entry raw JMH results are compared.


## Backpressure lifecycle fixture

The close/cancellation fixture uses a zero-extra-buffer rendezvous partition. A gated first handler deterministically blocks the next publisher; release, close and caller-cancellation paths assert the expected delivery result and lease cleanup. Repeated lifecycle fixture tests are correctness checks only; no JMH result is claimed until the manual benchmark matrix uploads raw measurements and environment metadata.


## Fixture lifecycle and owner-quiescence checks

The backpressure fixture gates the first downstream handler and uses `tryPublish` to discover the actual in-flight capacity across SharedFlow and the `channelFlow` forwarding hand-off. It stops only when `BUFFER_FULL` is returned, then verifies that the next suspending publisher remains active and owns the partition mutex. The fixture records every admitted ID and verifies exactly-once receipts after release. Cancellation, close and release are repeated in the stress suite.

The scope-release fixture does not treat `activePartitionCount(scopeId) == 0` as sufficient proof that a scope is quiescent. The bus evicts the final partition immediately before decrementing the upstream collection count. The fixture waits for the upstream count, partition count and publisher lease count to drain before calling `releaseScope`, preventing a teardown race from being misreported as a sequence-index failure. `ScopeReleaseBenchmarkSupportStressTest` covers 128 unrelated owners, 16 target keys and repeated invocation scopes. `BenchmarkFixtureTestSupport` preserves the primary test failure and attaches any teardown failure as suppressed context. These are correctness tests only; exact-head CI, JMH raw JSON and long-duration heap-retention profiling remain separate acceptance gates.
