package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * End-to-end scoped fan-out benchmark across multiple matching scope partitions.
 *
 * The publisher emits from the deepest scope. Each ancestor has an independent
 * SELF_AND_DESCENDANTS partition, and every collector receipt is awaited per operation.
 */
@State(Scope.Thread)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class ScopedPartitionEventBusBenchmark {
  @Param({"1", "4", "8"})
  public int hierarchyDepth;

  @Param({"1", "4"})
  public int collectorsPerPartition;

  private ScopedPartitionEventBusBenchmarkSupport support;

  @Setup
  public void setUp() {
    support = new ScopedPartitionEventBusBenchmarkSupport(
        hierarchyDepth,
        collectorsPerPartition
    );
    support.setUp();
  }

  @TearDown
  public void tearDown() {
    support.tearDown();
  }

  /** Measures leaf publication, ancestor routing, partition admission, and all collector receipts. */
  @Benchmark
  public int publishToEveryAncestorPartition() {
    return support.publishToEveryAncestorPartition();
  }
}
