/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.app.Activity
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.core.subscription.CompletionAwareSubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import dagger.hilt.android.EntryPointAccessors
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/** Observable lifecycle state for the Activity's child event domain. */
sealed interface ComposeActivityEventState {
  data object Pending : ComposeActivityEventState
  data class Ready(val domain: EventDomain) : ComposeActivityEventState
  data class Failed(val failure: Throwable) : ComposeActivityEventState
  data object Closed : ComposeActivityEventState
}

/**
 * A value object for UI effects that must be consumed at most once.
 *
 * State is kept in an atomic flag so recomposition or competing collectors cannot execute the
 * same effect twice. A null payload is still a consumable value; use [consumeResult] when null
 * is a valid payload.
 */
class ComposeActivityOneShotEvent<T> internal constructor(
  val sequence: Long,
  val payload: T,
) {
  private val consumed = AtomicBoolean(false)

  val isConsumed: Boolean
    get() = consumed.get()

  fun consumeResult(): Result<T>? =
    if (consumed.compareAndSet(false, true)) Result.success(payload) else null

  fun consume(): T? = consumeResult()?.getOrNull()
}

/**
 * Owns one Activity child domain under the process Application domain.
 *
 * The event runtime and cleanup scope are obtained from the Application's Hilt graph. The
 * Activity never owns or cancels either process-level object. Started collectors explicitly
 * cancel their subscription handles on STOP; the child domain itself is closed on DESTROY.
 */
class ComposeActivityEventCoordinator(
  private val activity: Activity,
  private val taskScheduler: ActivityTaskScheduler,
) : Closeable {

  // Activity instances are constructed before Android attaches their Application context.
  // Resolve the Hilt entry point lazily when start() runs from onCreate().
  private val entryPoint by lazy(LazyThreadSafetyMode.NONE) {
    EntryPointAccessors.fromApplication(
      activity.applicationContext,
      ComposeActivityEventEntryPoint::class.java,
    )
  }
  private val cleanupScope by lazy(LazyThreadSafetyMode.NONE) {
    entryPoint.applicationScope()
  }
  private val closed = AtomicBoolean(false)
  private val started = AtomicBoolean(false)
  private val stateLock = Any()
  private val applicationDomainReady = CompletableDeferred<EventDomain?>()
  private val mutableApplicationDomain = MutableStateFlow<EventDomain?>(null)
  private val domainReady = CompletableDeferred<EventDomain?>()
  private val mutableState = MutableStateFlow<ComposeActivityEventState>(
    ComposeActivityEventState.Pending,
  )
  private val eventSequence = AtomicLong(0L)
  private val activityScopeId = "activity-${UUID.randomUUID()}"

  val state: StateFlow<ComposeActivityEventState> = mutableState
  val applicationDomain: StateFlow<EventDomain?> = mutableApplicationDomain

  /** Starts domain creation once. The Application event runtime is a process singleton. */
  fun start() {
    if (!started.compareAndSet(false, true) || closed.get()) return
    taskScheduler.launchDefault {
      var createdDomain: EventDomain? = null
      try {
        val applicationDomain = entryPoint.applicationEventRuntime().applicationDomain()
        mutableApplicationDomain.value = applicationDomain
        applicationDomainReady.complete(applicationDomain)
        val domain = applicationDomain.createChild(
          id = activityScopeId,
          type = EventScopeType.ACTIVITY,
        )
        createdDomain = domain
        currentCoroutineContext().ensureActive()
        val accepted = synchronized(stateLock) {
          if (closed.get()) {
            false
          } else {
            mutableState.value = ComposeActivityEventState.Ready(domain)
            domainReady.complete(domain)
            true
          }
        }
        if (!accepted) {
          releaseDomain(domain)
          domainReady.complete(null)
        }
      } catch (cancelled: CancellationException) {
        createdDomain?.let(::releaseDomain)
        domainReady.cancel(cancelled)
        throw cancelled
      } catch (failure: Throwable) {
        synchronized(stateLock) {
          if (!closed.get()) {
            mutableState.value = ComposeActivityEventState.Failed(failure)
          }
          applicationDomainReady.completeExceptionally(failure)
          domainReady.completeExceptionally(failure)
        }
        throw failure
      }
    }
  }

  /** Waits for the process Application domain without transferring ownership to this Activity. */
  suspend fun awaitApplicationDomain(): EventDomain? {
    check(started.get()) { "Activity event coordinator has not been started" }
    return applicationDomainReady.await()
  }

  /** Waits for the Activity domain, returning null when the coordinator was closed. */
  suspend fun awaitDomain(): EventDomain? {
    check(started.get()) { "Activity event coordinator has not been started" }
    return domainReady.await()
  }

  /**
   * Collects continuously until the caller's lifecycle scope is cancelled.
   *
   * The subscription is explicitly cancelled and joined in a NonCancellable cleanup section,
   * because EventDomain owns the subscription independently of the caller's STARTED job.
   */
  suspend fun <T : Event> collect(
    topic: EventTopic<T>,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
    onEvent: suspend (EventEnvelope<T>) -> Unit,
  ) {
    val domain = awaitDomain() ?: return
    val handle = domain.subscribe(
      topic = topic,
      mode = mode,
      options = options,
      onEvent = onEvent,
    )
    val completion = CompletableDeferred<Throwable?>()
    val completionHandle =
      (handle as? CompletionAwareSubscriptionHandle)?.invokeOnCompletion { cause ->
        completion.complete(cause)
      }
    try {
      val cause = if (completionHandle != null) {
        completion.await()
      } else {
        handle.join()
        null
      }
      if (cause != null) throw cause
      error("Activity event subscription completed before its STARTED owner was cancelled")
    } finally {
      completionHandle?.dispose()
      withContext(NonCancellable) {
        handle.cancelAndJoin()
      }
    }
  }

  /**
   * Waits for one matching event and then removes its subscription.
   *
   * The first delivered envelope wins. The subscription is cancelled even when the caller is
   * cancelled, so the one-shot waiter cannot remain attached to the Activity domain.
   */
  suspend fun <T : Event> awaitOneShot(
    topic: EventTopic<T>,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
  ): EventEnvelope<T> {
    val domain = awaitDomain()
      ?: throw CancellationException("Activity event domain is closed")
    val result = CompletableDeferred<EventEnvelope<T>>()
    val handle = domain.subscribe(
      topic = topic,
      mode = mode,
      options = options,
    ) { envelope ->
      result.complete(envelope)
    }
    val completionHandle =
      (handle as? CompletionAwareSubscriptionHandle)?.invokeOnCompletion { cause ->
        if (!result.isCompleted) {
          result.completeExceptionally(
            cause ?: IllegalStateException("One-shot Activity event subscription completed without an event"),
          )
        }
      }
    try {
      return result.await()
    } finally {
      completionHandle?.dispose()
      withContext(NonCancellable) {
        handle.cancelAndJoin()
      }
    }
  }

  fun <T> oneShot(payload: T): ComposeActivityOneShotEvent<T> =
    ComposeActivityOneShotEvent(eventSequence.incrementAndGet(), payload)

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    val domain = synchronized(stateLock) {
      val current = mutableState.value
      mutableState.value = ComposeActivityEventState.Closed
      (current as? ComposeActivityEventState.Ready)?.domain
    }
    if (domain != null) {
      releaseDomain(domain)
    } else if (!domainReady.isCompleted) {
      domainReady.complete(null)
    }
    if (!applicationDomainReady.isCompleted) {
      applicationDomainReady.complete(null)
    }
  }

  private fun releaseDomain(domain: EventDomain) {
    cleanupScope.launch {
      try {
        domain.close()
      } catch (failure: Throwable) {
        logger.error(
          "Unable to close Activity event domain {}",
          domain.scope.id.value,
          failure,
        )
      }
    }
  }

  private companion object {
    val logger = LoggerFactory.getLogger(ComposeActivityEventCoordinator::class.java)
  }
}
