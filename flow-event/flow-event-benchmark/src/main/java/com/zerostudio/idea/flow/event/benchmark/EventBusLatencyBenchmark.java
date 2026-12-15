package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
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
 * Sample-time latency benchmark for one publish through receipt by all active collectors.
 *
 * JMH sample-time output reports latency distributions (including p50/p90/p95/p99); this is
 * intentionally separate from throughput benchmarks so throughput averages are not presented
 * as tail-latency measurements.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class EventBusLatencyBenchmark {
  @Param({"1", "8", "32"})
  public int subscriberCount;

  private InMemoryEventBusBenchmarkSupport support;

  @Setup(Level.Trial)
  public void setUp() {
    support = new InMemoryEventBusBenchmarkSupport(subscriberCount);
    support.setUp();
  }

  @TearDown(Level.Trial)
  public void tearDown() {
    support.tearDown();
  }

  /** One measured sample includes admission and receipt by every configured collector. */
  @Benchmark
  public int publishOneAndAwaitEveryCollector() {
    return support.publishOneAndAwaitEveryCollector();
  }
}
