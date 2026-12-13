package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Registry-scale and lifecycle-churn benchmark for independently scoped EventBus partitions.
 *
 * Each JMH worker owns a separate bus. Stable partitions exercise registry lookup scale while
 * every measured operation creates, receives one event in, and fully releases an ephemeral
 * partition including its retained sequence state.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class PartitionLifecycleEventBusBenchmark {
  @Param({"1", "8", "32", "128"})
  public int backgroundPartitionCount;

  private PartitionLifecycleBenchmarkSupport support;

  @Setup
  public void setUp() {
    support = new PartitionLifecycleBenchmarkSupport(backgroundPartitionCount);
    support.setUp();
  }

  @TearDown
  public void tearDown() {
    support.tearDown();
  }

  /** Measures ephemeral partition registration, delivery, unregister, and sequence release. */
  @Benchmark
  public int createPublishAndReleasePartition() {
    return support.createPublishAndReleasePartition();
  }
}
