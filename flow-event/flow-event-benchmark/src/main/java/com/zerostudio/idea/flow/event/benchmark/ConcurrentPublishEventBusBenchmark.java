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
 * Shared-state concurrent publisher benchmark.
 *
 * Run with multiple JMH worker threads (for example -t 1, -t 4, and -t 8) to measure contention
 * on one topic/scope partition while all publishers share the same bounded broadcast stream.
 */
@State(Scope.Benchmark)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class ConcurrentPublishEventBusBenchmark {
  @Param({"1", "8", "32"})
  public int subscriberCount;

  private InMemoryEventBusBenchmarkSupport support;

  @Setup
  public void setUp() {
    support = new InMemoryEventBusBenchmarkSupport(subscriberCount);
    support.setUp();
  }

  @TearDown
  public void tearDown() {
    support.tearDown();
  }

  /** Measures one concurrent publisher admission per JMH operation. */
  @Benchmark
  public int publishOneFromSharedPublisherPool() {
    return support.publishOne();
  }
}
