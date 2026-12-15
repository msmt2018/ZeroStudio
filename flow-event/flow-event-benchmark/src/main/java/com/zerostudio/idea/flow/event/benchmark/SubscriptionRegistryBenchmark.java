package com.zerostudio.idea.flow.event.benchmark;

import com.zerostudio.idea.flow.event.core.scope.EventScope;
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher;
import com.zerostudio.idea.flow.event.core.scope.EventScopeType;
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistration;
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistrationGroup;
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistry;
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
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
import org.openjdk.jmh.infra.Blackhole;

/**
 * Measures the immutable-snapshot routing read path and registration snapshot rebuild cost.
 *
 * <p>This benchmark deliberately isolates SubscriptionRegistry from coroutine scheduling,
 * SharedFlow buffering and subscriber callback work. It is a microbenchmark, not an end-to-end
 * event-bus throughput claim.
 */
@State(org.openjdk.jmh.annotations.Scope.Thread)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class SubscriptionRegistryBenchmark {
  private static final String TOPIC = "benchmark.registry.routing";

  @Param({"1", "8", "32", "128"})
  public int registrationCount;

  private SubscriptionRegistry<Long> registry;
  private EventScope eventScope;
  private final List<SubscriptionRegistration> registrations = new ArrayList<>();
  private List<SubscriptionSpec<Long>> batchSpecifications;
  private long nextValue;
  private final BlackholeConsumer consumer = new BlackholeConsumer();

  @Setup(Level.Trial)
  public void setUp() {
    registry = new SubscriptionRegistry<>();

    EventScope workspace = EventScope.of("benchmark-workspace", EventScopeType.WORKSPACE);
    EventScope project = EventScope.of("benchmark-project", EventScopeType.PROJECT, workspace);
    EventScope document = EventScope.of("benchmark-document", EventScopeType.DOCUMENT, project);
    eventScope = EventScope.of("benchmark-editor", EventScopeType.EDITOR_INSTANCE, document);

    EventScope[] ancestors = {workspace, project, document, eventScope};
    batchSpecifications = new ArrayList<>(registrationCount);
    for (int index = 0; index < registrationCount; index++) {
      EventScope subscriptionScope = ancestors[index % ancestors.length];
      registrations.add(
          registry.register(
              TOPIC,
              subscriptionScope,
              EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
              (long) index));
      batchSpecifications.add(
          new SubscriptionSpec<>(
              TOPIC,
              subscriptionScope,
              EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
              (long) (registrationCount + index)));
    }
  }

  @TearDown(Level.Trial)
  public void tearDown() {
    for (SubscriptionRegistration registration : registrations) {
      registration.close();
    }
    registrations.clear();
    registry.clear();
  }

  /** Measures allocation-free traversal of a stable routing snapshot. */
  @Benchmark
  public int dispatchSnapshot(Blackhole blackhole) {
    consumer.blackhole = blackhole;
    return registry.forEachMatching(TOPIC, eventScope, consumer);
  }

  /** Measures registration plus immutable routing snapshot publication and lease removal. */
  @Benchmark
  public boolean registerAndUnregister() {
    SubscriptionRegistration registration =
        registry.register(
            TOPIC,
            eventScope,
            EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
            nextValue++);
    registration.close();
    return registration.isClosed();
  }

  /**
   * Measures atomic batch registration and one-snapshot removal for domain/plugin activation.
   *
   * <p>Specifications are prepared during trial setup so the measured operation isolates registry
   * validation, index mutation, and immutable snapshot publication rather than fixture creation.
   */
  @Benchmark
  public boolean registerBatchAndUnregister() {
    SubscriptionRegistrationGroup group = registry.registerAll(batchSpecifications);
    group.close();
    return group.isClosed() && group.getSize() == registrationCount;
  }

  private static final class BlackholeConsumer implements Function1<Long, Unit> {
    private Blackhole blackhole;

    @Override
    public Unit invoke(Long value) {
      blackhole.consume(value);
      return Unit.INSTANCE;
    }
  }
}
