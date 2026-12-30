/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.app

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns Activity-bound resources and releases them in reverse registration order.
 *
 * Use for listeners, observers, receivers, callback registrations, native handles and other
 * resources that do not already have a lifecycle-aware owner. Registration and close are
 * thread-safe. A resource registered after close is immediately closed and rejected.
 */
class ActivityResourceScope : Closeable {

  private val lock = Any()
  private val closed = AtomicBoolean(false)
  private val resources = ArrayList<Closeable>()

  fun <T : Closeable> own(resource: T): T {
    synchronized(lock) {
      if (!closed.get()) {
        resources += resource
        return resource
      }
    }
    resource.close()
    throw IllegalStateException("Activity resource scope is already closed")
  }

  /**
   * Registers a cleanup action. The returned handle can release the resource early;
   * the action is guaranteed to execute at most once.
   */
  fun register(cleanup: () -> Unit): Closeable {
    val handle = CleanupHandle(cleanup)
    return own(handle)
  }

  override fun close() {
    val owned = synchronized(lock) {
      if (!closed.compareAndSet(false, true)) return
      resources.asReversed().toList().also { resources.clear() }
    }

    var failure: Throwable? = null
    owned.forEach { resource ->
      try {
        resource.close()
      } catch (closeFailure: Throwable) {
        if (failure == null) {
          failure = closeFailure
        } else if (failure !== closeFailure) {
          failure.addSuppressed(closeFailure)
        }
      }
    }
    failure?.let { throw IllegalStateException("One or more Activity resources failed to close", it) }
  }

  val isClosed: Boolean
    get() = closed.get()

  private class CleanupHandle(
    private val cleanup: () -> Unit,
  ) : Closeable {
    private val closed = AtomicBoolean(false)

    override fun close() {
      if (closed.compareAndSet(false, true)) {
        cleanup()
      }
    }
  }
}
