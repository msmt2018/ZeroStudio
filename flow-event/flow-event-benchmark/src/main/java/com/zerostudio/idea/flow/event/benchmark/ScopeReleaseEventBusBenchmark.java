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
 * Measures ScopeId-local sequence reclamation with unrelated retained scopes in the same bus.
 *
 * Invocation fixtures are prepared outside the measured method. Parameters vary both unrelated
 * owner count and the number of sequence keys owned by the target scope.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class ScopeReleaseEventBusBenchmark {
  @Param({"1", "8", "32", "128"})
  public int backgroundScopeCount;

  @Param({"1", "4", "16"})
  public int targetSequenceKeyCount;

  private ScopeReleaseBenchmarkSupport support;

  @Setup(Level.Trial)
  public void setUp() {
    support = new ScopeReleaseBenchmarkSupport(backgroundScopeCount, targetSequenceKeyCount);
    support.setUp();
  }

  @Setup(Level.Invocation)
  public void prepareTargetScope() {
    support.prepareTargetScope();
  }

  @Benchmark
  public int releaseOneScopeSequenceState() {
    return support.releaseTargetScope();
  }

  @TearDown(Level.Invocation)
  public void verifyTargetScopeReleased() {
    support.verifyTargetScopeReleased();
  }

  @TearDown(Level.Trial)
  public void tearDown() {
    support.tearDown();
  }
}
