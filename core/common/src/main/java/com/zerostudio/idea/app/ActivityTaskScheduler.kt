/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single cancellation owner for Activity-scoped work.
 *
 * All jobs are children of one SupervisorJob. A failed child does not cancel unrelated
 * work, but its exception is delivered to the Activity failure callback on the main thread.
 * Lifecycle-bound work is restarted on START and cancelled on STOP. close() is idempotent.
 */
class ActivityTaskScheduler internal constructor(
  private val lifecycle: Lifecycle,
  private val onFailure: (Throwable) -> Unit,
) : Closeable {

  private val closed = AtomicBoolean(false)
  private val rootJob = SupervisorJob()
  private val mainHandler = Handler(Looper.getMainLooper())
  private val exceptionHandler = CoroutineExceptionHandler { _, failure ->
    if (!closed.get()) {
      if (Looper.myLooper() == Looper.getMainLooper()) {
        onFailure(failure)
      } else {
        mainHandler.post {
          if (!closed.get()) onFailure(failure)
        }
      }
    }
  }
  private val scope = CoroutineScope(
    rootJob + Dispatchers.Main.immediate + exceptionHandler,
  )

  fun launchMain(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.Main.immediate,
    start = start,
    block = block,
  )

  fun launchDefault(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.Default,
    start = start,
    block = block,
  )

  fun launchIo(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = scope.launch(
    context = Dispatchers.IO,
    start = start,
    block = block,
  )

  /**
   * Runs [block] only while the Activity is STARTED. The child block is cancelled
   * on STOP and restarted on the next START without accumulating collectors.
   */
  fun launchStarted(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = launchAtLeast(Lifecycle.State.STARTED, start, block)

  /** Runs [block] only while the Activity is RESUMED. */
  fun launchResumed(
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job = launchAtLeast(Lifecycle.State.RESUMED, start, block)

  /** Runs [block] while the Activity is at least in [state]. */
  fun launchAtLeast(
    state: Lifecycle.State,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
  ): Job {
    require(state != Lifecycle.State.INITIALIZED && state != Lifecycle.State.DESTROYED) {
      "repeatOnLifecycle requires a state between CREATED and RESUMED"
    }
    return scope.launch(start = start) {
      lifecycle.repeatOnLifecycle(state) {
        block(this)
      }
    }
  }

  /** Switches to Main.immediate without creating an unmanaged scope. */
  suspend fun onMain(block: () -> Unit) {
    withContext(Dispatchers.Main.immediate) {
      block()
    }
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      rootJob.cancel(CancellationException("Activity destroyed"))
    }
  }

  val isClosed: Boolean
    get() = closed.get()
}
