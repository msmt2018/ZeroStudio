/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.slf4j.LoggerFactory

/**
 * Privacy-safe, Activity-local lifecycle diagnostics.
 *
 * This controller deliberately does not sample Flow Event queue/runtime metrics. Those metrics
 * remain exclusively owned by ApplicationDiagnosticsController and its consent-gated exporter.
 * Activity diagnostics retain only aggregate durations, counters and exception class names.
 */
data class ComposeActivityDiagnosticsSnapshot(
  val activityInstanceId: String,
  val createdAtElapsedNanos: Long,
  val hostReadyAtElapsedNanos: Long?,
  val firstFrameAtElapsedNanos: Long?,
  val createToHostReadyMillis: Long?,
  val createToFirstFrameMillis: Long?,
  val taskFailureCount: Long,
  val resourceReleaseFailureCount: Long,
  val lastFailureType: String?,
  val isClosed: Boolean,
)

/**
 * Tracks startup, first rendered frame, task failures and cleanup failures for one Activity.
 *
 * No event payloads, exception messages, file paths, user identifiers or stack traces are
 * retained. The first-frame listener is detached after the first draw or on close.
 */
class ComposeActivityDiagnostics(
  private val clockNanos: () -> Long = SystemClock::elapsedRealtimeNanos,
  activityInstanceId: String = java.util.UUID.randomUUID().toString(),
) : Closeable {

  private val lock = Any()
  private val closed = AtomicBoolean(false)
  private val started = AtomicBoolean(false)
  private val firstFrameRecorded = AtomicBoolean(false)
  private val taskFailures = AtomicLong(0L)
  private val releaseFailures = AtomicLong(0L)
  private val createdAt = AtomicLong(0L)
  private val hostReadyAt = AtomicLong(0L)
  private val firstFrameAt = AtomicLong(0L)
  private var firstDrawObserver: ViewTreeObserver? = null
  private var firstDrawListener: ViewTreeObserver.OnDrawListener? = null

  private val mutableSnapshot = MutableStateFlow(
    ComposeActivityDiagnosticsSnapshot(
      activityInstanceId = activityInstanceId,
      createdAtElapsedNanos = 0L,
      hostReadyAtElapsedNanos = null,
      firstFrameAtElapsedNanos = null,
      createToHostReadyMillis = null,
      createToFirstFrameMillis = null,
      taskFailureCount = 0L,
      resourceReleaseFailureCount = 0L,
      lastFailureType = null,
      isClosed = false,
    ),
  )

  val snapshot: StateFlow<ComposeActivityDiagnosticsSnapshot> =
    mutableSnapshot.asStateFlow()

  /** Marks entry into Activity.onCreate; safe to call only once. */
  fun start() {
    if (closed.get() || !started.compareAndSet(false, true)) return
    val now = clockNanos().coerceAtLeast(0L)
    createdAt.set(now)
    updateSnapshot { it.copy(createdAtElapsedNanos = now) }
  }

  /** Marks that the Activity host has installed its Compose content. */
  fun markHostReady() {
    if (closed.get() || !started.get()) return
    val now = clockNanos().coerceAtLeast(createdAt.get())
    if (hostReadyAt.compareAndSet(0L, now)) {
      updateSnapshot {
        it.copy(
          hostReadyAtElapsedNanos = now,
          createToHostReadyMillis = elapsedMillis(createdAt.get(), now),
        )
      }
    }
  }

  /**
   * Observes the first actual decor-view draw, rather than treating first composition as a
   * rendered frame. The listener removes itself after the first draw.
   */
  fun observeFirstFrame(decorView: View) {
    if (closed.get() || !started.get() || firstFrameRecorded.get()) return
    synchronized(lock) {
      if (closed.get() || firstFrameRecorded.get() || firstDrawListener != null) return
      val observer = decorView.viewTreeObserver
      if (!observer.isAlive) return
      val listener = ViewTreeObserver.OnDrawListener {
        if (firstFrameRecorded.compareAndSet(false, true)) {
          val now = clockNanos().coerceAtLeast(createdAt.get())
          firstFrameAt.set(now)
          updateSnapshot {
            it.copy(
              firstFrameAtElapsedNanos = now,
              createToFirstFrameMillis = elapsedMillis(createdAt.get(), now),
            )
          }
          decorView.post { detachFirstFrameListener() }
        }
      }
      firstDrawObserver = observer
      firstDrawListener = listener
      observer.addOnDrawListener(listener)
    }
  }

  /** Records a task failure without retaining its message, stack or payload. */
  fun recordTaskFailure(failure: Throwable) {
    if (closed.get()) return
    incrementSaturated(taskFailures)
    val failureType = failure.javaClass.name.take(MAX_FAILURE_TYPE_LENGTH)
    val accepted = updateSnapshotIfOpen {
      it.copy(taskFailureCount = taskFailures.get(), lastFailureType = failureType)
    }
    if (accepted) {
      logger.error("Compose Activity task failed; type={}", failureType)
    }
  }

  /** Records an Activity-owned resource cleanup failure without logging sensitive details. */
  fun recordResourceReleaseFailure(failure: Throwable) {
    if (closed.get()) return
    incrementSaturated(releaseFailures)
    val failureType = failure.javaClass.name.take(MAX_FAILURE_TYPE_LENGTH)
    val accepted = updateSnapshotIfOpen {
      it.copy(
        resourceReleaseFailureCount = releaseFailures.get(),
        lastFailureType = failureType,
      )
    }
    if (accepted) {
      logger.error("Compose Activity resource release failed; type={}", failureType)
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    detachFirstFrameListener()
    updateSnapshot { it.copy(isClosed = true) }
  }

  private fun detachFirstFrameListener() {
    synchronized(lock) {
      val observer = firstDrawObserver
      val listener = firstDrawListener
      if (observer != null && listener != null && observer.isAlive) {
        runCatching { observer.removeOnDrawListener(listener) }
      }
      firstDrawObserver = null
      firstDrawListener = null
    }
  }

  private fun updateSnapshot(
    transform: (ComposeActivityDiagnosticsSnapshot) -> ComposeActivityDiagnosticsSnapshot,
  ) {
    synchronized(lock) {
      mutableSnapshot.value = transform(mutableSnapshot.value)
    }
  }

  private fun updateSnapshotIfOpen(
    transform: (ComposeActivityDiagnosticsSnapshot) -> ComposeActivityDiagnosticsSnapshot,
  ): Boolean = synchronized(lock) {
    if (closed.get()) {
      false
    } else {
      mutableSnapshot.value = transform(mutableSnapshot.value)
      true
    }
  }

  private fun incrementSaturated(counter: AtomicLong): Long =
    counter.updateAndGet { current -> if (current == Long.MAX_VALUE) current else current + 1L }

  private fun elapsedMillis(start: Long, end: Long): Long =
    ((end - start).coerceAtLeast(0L)) / NANOS_PER_MILLI

  private companion object {
    const val NANOS_PER_MILLI = 1_000_000L
    const val MAX_FAILURE_TYPE_LENGTH = 160
    val logger = LoggerFactory.getLogger(ComposeActivityDiagnostics::class.java)
  }
}
