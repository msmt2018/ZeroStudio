# Flow Event Core JVM Benchmarks

This module contains isolated JMH benchmarks for Core routing internals. It is deliberately
excluded from all application runtime dependency graphs.

## Current benchmark coverage

- `SubscriptionRegistryBenchmark.dispatchSnapshot`: immutable routing-snapshot traversal at
  1, 8, 32, and 128 registrations, including ancestor/descendant scope routing.
- `SubscriptionRegistryBenchmark.registerAndUnregister`: registration, immutable snapshot
  rebuild, and idempotent lease removal at the same registry sizes.

The module also contains end-to-end in-memory bus benchmarks:

- `InMemoryEventBusBenchmark.publishBatchAdmission`: batches 64 suspending publishes and measures bounded partition admission for 1, 8, and 32 independent collectors.
- `InMemoryEventBusBenchmark.publishBatchAndAwaitEveryCollector`: uses the same bounded topology but waits until every collector has received every event in the batch. This measures collector receipt, not completion of arbitrary application handler work.
- `ConcurrentPublishEventBusBenchmark.publishOneFromSharedPublisherPool`: shared JMH benchmark state with a single topic/scope partition and concurrent publisher threads. This measures publisher contention on the partition's serialized admission path while the configured 1/8/32 collectors consume the broadcast stream. Configure the worker count with `-PjmhThreads=1`, `-PjmhThreads=4`, or `-PjmhThreads=8`; the benchmark state is shared across those workers.
- `ScopedPartitionEventBusBenchmark.publishToEveryAncestorPartition`: publishes from the deepest node in a scope hierarchy while every ancestor owns an independent `SELF_AND_DESCENDANTS` partition. Parameters cover hierarchy depth 1/4/8 and 1/4 collectors per partition; each invocation waits for every collector receipt, preventing an admission-only run from accumulating unbounded outstanding work.
- `EventBusLatencyBenchmark.publishOneAndAwaitEveryCollector`: JMH `SampleTime` mode, one event per sample, waiting for every configured collector to receive it. The resulting sample distribution reports latency percentiles and is distinct from throughput-mode measurements.
- `BackpressureLifecycleBenchmark.releaseSlowConsumerAndResumePublisher`, `closeBusAndUnblockPublisher`, and `cancelPublisherAndReleaseEmitter`: JMH `SampleTime` measurements over a deterministically saturated one-slot partition. Invocation setup blocks the first collector handler, fills the complete in-flight capacity until `BUFFER_FULL` (including the rendezvous hand-off), starts a publisher undispatched, and verifies `PUBLISH_IN_PROGRESS` before timing consumer release, bus shutdown, or caller cancellation. Each invocation gets a fresh bus and tears down its coroutine ownership tree. JUnit fixture tests exercise both release and close paths in the module verification workflow.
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
The dedicated event latency entry point uses sample-time mode and measures end-to-end collector receipt. The backpressure lifecycle entry point measures the time from releasing a deliberately stalled handler until the blocked publisher completes, and the time from closing a saturated bus until that publisher observes CLOSED, and caller cancellation until the publisher plus its bus-owned suspended emitter terminate. Invocation fixture construction is excluded from the measured operation; these samples include coroutine resumption/scheduling and are not pure internal instruction timings. Neither benchmark measures arbitrary application handler completion beyond the explicit test handler.

For reproducible comparisons, record the commit SHA, JDK vendor/version, VM flags, CPU model,
operating system, JMH warmup/measurement/fork settings, and raw JSON output. Do not compare results
collected under different runtime or machine configurations as if they were directly equivalent.

## Extension criteria

The suite now covers shared-state multi-publisher contention on one exact-scope partition, multi-partition ancestor fan-out over scope hierarchy depths 1/4/8, and deterministic slow-consumer backpressure release plus close-unblock latency. Remaining gaps are multi-partition concurrent publishers, partition-scale expansion, and long-duration allocation/heap-retention profiling. The source suite compiles in CI, but no JMH performance results have yet been collected. Keep all benchmark-only dependencies out of `:flow-event:flow-event-core` and app modules.
