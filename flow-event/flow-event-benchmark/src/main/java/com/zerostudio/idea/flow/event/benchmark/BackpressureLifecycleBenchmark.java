package com.zerostudio.idea.flow.event.benchmark;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Fork;

/**
 * Sample-time measurements for a publisher blocked by a rendezvous partition whose downstream handler is deliberately gated.
 *
 * Invocation-level fixture creation is excluded from the measured operation. Each sample starts
 * with a fresh rendezvous bus and a collector blocked in its first handler. Setup discovers the
 * actual SharedFlow/channelFlow in-flight saturation boundary via tryPublish/BUFFER_FULL, then
 * starts a publisher suspended on admission. The event count is not hard-coded.
 */
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5)
@Measurement(iterations = 8)
@Fork(2)
@State(Scope.Thread)
public class BackpressureLifecycleBenchmark {
  private BackpressureLifecycleBenchmarkSupport support;

  @Setup(Level.Invocation)
  public void setUp() {
    support = new BackpressureLifecycleBenchmarkSupport();
    support.setUp();
  }

  @TearDown(Level.Invocation)
  public void tearDown() {
    support.tearDown();
    support = null;
  }

  @Benchmark
  public int releaseSlowConsumerAndResumePublisher() {
    return support.releaseBackpressure();
  }

  @Benchmark
  public int closeBusAndUnblockPublisher() {
    return support.closeWhileBackpressured();
  }

  @Benchmark
  public int cancelPublisherAndReleaseEmitter() {
    return support.cancelPublisherWhileBackpressured();
  }
}
