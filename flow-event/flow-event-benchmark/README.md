# Flow Event Core JVM Benchmarks

This module contains isolated JMH benchmarks for Core routing internals. It is deliberately
excluded from all application runtime dependency graphs.

## Current benchmark coverage

- `SubscriptionRegistryBenchmark.dispatchSnapshot`: immutable routing-snapshot traversal at
  1, 8, 32, and 128 registrations, including ancestor/descendant scope routing.
- `SubscriptionRegistryBenchmark.registerAndUnregister`: registration, immutable snapshot
  rebuild, and idempotent lease removal at the same registry sizes.

These are registry microbenchmarks. They do not measure end-to-end EventBus throughput,
SharedFlow fan-out, consumer processing latency, Android scheduling, or device performance.
No performance improvement is claimed until reproducible result files are collected and compared.

## Run

Use a JDK 17+ environment matching the repository's Gradle toolchain:

```bash
./gradlew :flow-event:flow-event-benchmark:jmh
```

The task runs JMH with the GC profiler. JMH prints throughput and allocation/GC measurements.
For percentile latency, run the benchmark in sample-time mode with an explicit percentile output
configuration rather than treating throughput-mode averages as tail latency.

For reproducible comparisons, record the commit SHA, JDK vendor/version, VM flags, CPU model,
operating system, JMH warmup/measurement/fork settings, and raw JSON output. Do not compare results
collected under different runtime or machine configurations as if they were directly equivalent.

## Extension criteria

Add end-to-end bus benchmarks only with explicit lifecycle setup/teardown, stable subscriber
readiness, bounded buffers, and a clear distinction between admission, collector receipt, and
handler completion. Include single/multiple publishers, subscriber counts, scope depth, partition
counts, backpressure, cancellation latency, and allocation profiling. Keep all benchmark-only
dependencies out of `:flow-event:flow-event-core` and app modules.
