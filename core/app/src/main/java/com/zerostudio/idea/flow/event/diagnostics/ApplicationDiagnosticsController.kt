package com.zerostudio.idea.flow.event.diagnostics

import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import com.zerostudio.idea.flow.event.runtime.monitoring.CoreQueueObserverAdapter
import com.zerostudio.idea.flow.event.runtime.monitoring.DiagnosticsEventExporter
import com.zerostudio.idea.flow.event.runtime.monitoring.DiagnosticsSamplingPolicy
import com.zerostudio.idea.flow.event.runtime.monitoring.InMemoryDiagnosticsEventSink
import com.zerostudio.idea.flow.event.runtime.monitoring.PeriodicEventSampler
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Application composition-root owner for consented periodic diagnostics.
 *
 * Sampling starts only after the Runtime is ready and consent is persisted. The Hub owns the
 * sampler's coroutine lifetime; this controller owns opt-in/revocation and the bounded local sink.
 */
@Singleton
public class ApplicationDiagnosticsController @Inject constructor(
  private val runtime: ApplicationEventRuntime,
  private val bus: InMemoryEventBus,
  private val consent: SharedPreferencesDiagnosticsExportConsent,
  private val observer: ConsentAwareRuntimeEventObserver,
  private val exporter: DiagnosticsEventExporter,
  private val sink: InMemoryDiagnosticsEventSink,
  private val policy: DiagnosticsSamplingPolicy,
) {
  private val lock = Mutex()
  private val failedSamples = AtomicLong(0L)
  @Volatile private var sampler: PeriodicEventSampler? = null

  public val isSampling: Boolean
    get() = sampler?.isActive == true

  public val failedSampleCount: Long
    get() = failedSamples.get()

  /** Starts sampling after Runtime startup, but only when persisted consent is already enabled. */
  public suspend fun startIfConsented() {
    lock.withLock {
      if (!consent.isGranted() || sampler?.isActive == true) return
      sampler = runtime.startPeriodicSampling(
        intervalMillis = policy.intervalMillis,
        initialDelayMillis = policy.initialDelayMillis,
        onSample = { hub ->
          if (consent.isGranted()) {
            val startedAt = System.nanoTime()
            val scopes = hub.domains
              .asSequence()
              .take(policy.maxScopeCount)
              .map { it.scopeId }
              .toList()
            val coreSnapshot =
              CoreQueueObserverAdapter(
                bus = bus,
                scopes = scopes,
                maxScopes = policy.maxScopeCount,
              ).snapshot()
            val projectionDuration = (System.nanoTime() - startedAt).coerceAtLeast(0L)
            exporter.export(
              hub = hub,
              coreQueue = coreSnapshot,
              samplingDurationNanos = projectionDuration,
            )
          } else {
            observer.clear()
            sink.clear()
          }
        },
        onFailure = {
          failedSamples.updateAndGet { current ->
            if (current == Long.MAX_VALUE) current else current + 1L
          }
        },
      )
    }
  }

  /** Persists the user's choice and applies revocation to active sampling and retained data. */
  public suspend fun setExportConsent(granted: Boolean) {
    consent.setGranted(granted)
    if (granted) {
      startIfConsented()
    } else {
      lock.withLock {
        sampler?.closeAndJoin()
        sampler = null
        observer.clear()
        sink.clear()
      }
    }
  }

  /** Stops the Hub-owned sampler; Runtime close remains the final lifecycle authority. */
  public suspend fun stop() {
    lock.withLock {
      sampler?.closeAndJoin()
      sampler = null
    }
  }
}
