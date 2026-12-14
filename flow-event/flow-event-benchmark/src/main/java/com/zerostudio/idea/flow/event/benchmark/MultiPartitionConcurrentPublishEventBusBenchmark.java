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
 * Shared-state concurrent publishers over multiple independently buffered scope partitions.
 *
 * JMH workers share one bus and publish from the leaf scope. Every operation waits for the exact
 * event to be received by all collectors in all matching ancestor partitions.
 */
@State(Scope.Benchmark)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class MultiPartitionConcurrentPublishEventBusBenchmark {
  @Param({"1", "4", "8"})
  public int hierarchyDepth;

  @Param({"1", "4"})
  public int collectorsPerPartition;

  private MultiPartitionConcurrentPublishBenchmarkSupport support;

  @Setup
  public void setUp() {
    support = new MultiPartitionConcurrentPublishBenchmarkSupport(
        hierarchyDepth,
        collectorsPerPartition,
        false
    );
    support.setUp();
  }

  @TearDown
  public void tearDown() {
    support.tearDown();
  }

  /** Measures concurrent fan-out admission and receipt across all matching partitions. */
  @Benchmark
  public int publishOneFromSharedPublisherPoolToEveryPartition() {
    return support.publishOneAndAwaitEveryCollector();
  }
}
