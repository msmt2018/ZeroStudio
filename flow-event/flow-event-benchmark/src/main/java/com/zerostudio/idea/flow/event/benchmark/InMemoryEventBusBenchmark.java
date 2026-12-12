package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/** JMH entry points for full in-memory event publication and collector fan-out. */
@State(Scope.Thread)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class InMemoryEventBusBenchmark {
  private static final int BATCH_SIZE = 64;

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

  /** Measures bounded stream admission for 64 events per benchmark invocation. */
  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public int publishBatchAdmission() {
    return support.publishBatchAdmission();
  }

  /** Measures admission plus receipt of the batch by every collector. */
  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public int publishBatchAndAwaitEveryCollector() {
    return support.publishBatchAndAwaitEveryCollector();
  }
}
