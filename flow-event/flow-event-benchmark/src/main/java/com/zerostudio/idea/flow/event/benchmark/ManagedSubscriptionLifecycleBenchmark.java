package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Measures managed Flow subscription creation and cancellation under stable fan-out load.
 *
 * <p>Each worker owns an isolated bus. Stable collector counts cover small through high fan-out
 * partitions; the measured operation adds one subscription and waits for deterministic upstream
 * registration and cleanup barriers.
 */
@State(org.openjdk.jmh.annotations.Scope.Thread)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class ManagedSubscriptionLifecycleBenchmark {
  @Param({"1", "8", "32", "128"})
  public int stableCollectorCount;

  private ManagedSubscriptionLifecycleBenchmarkSupport support;

  @Setup(Level.Trial)
  public void setUp() {
    support = new ManagedSubscriptionLifecycleBenchmarkSupport(stableCollectorCount);
    support.start();
  }

  @TearDown(Level.Trial)
  public void tearDown() {
    if (support != null) {
      support.close();
      support = null;
    }
  }

  @Benchmark
  public void subscribeAndCancel() {
    support.subscribeAndCancel();
  }
}
