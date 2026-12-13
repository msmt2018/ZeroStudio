/*
 * Copyright © 2026 Github Lzhiyong
 * Algorithmic adaptation by ZeroStudio contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.zerostudio.idea.editor.presentation.rendering

/**
 * Per-frame budget for optional renderer work. The first unit always runs to guarantee progress;
 * subsequent units are deferred once measured monotonic time reaches the configured budget.
 * Callers must never defer work required to replace stale visible text.
 */
class EditorFrameBudget(
  budgetMillis: Float,
  private val nanoTime: () -> Long = System::nanoTime,
) {
  private var budgetNanos = toNanos(budgetMillis)
  private var spentNanos = 0L
  private var measuredWork = false

  var budgetMillis: Float
    get() = budgetNanos / NANOS_PER_MILLISECOND.toFloat()
    set(value) { budgetNanos = toNanos(value) }

  val isSpent: Boolean get() = measuredWork && spentNanos >= budgetNanos
  var hasDeferred: Boolean = false
    private set

  fun reset() {
    spentNanos = 0L
    measuredWork = false
    hasDeferred = false
  }

  fun defer() { hasDeferred = true }

  fun tryRun(work: () -> Unit): Boolean {
    if (isSpent) {
      defer()
      return false
    }
    measure(work)
    return true
  }

  fun <T> measure(work: () -> T): T {
    val startedAt = nanoTime()
    measuredWork = true
    try {
      return work()
    } finally {
      val elapsed = nanoTime() - startedAt
      if (elapsed > 0L) spend(elapsed)
    }
  }

  fun spend(nanos: Long) {
    require(nanos >= 0L) { "Elapsed frame time cannot be negative" }
    spentNanos = if (Long.MAX_VALUE - spentNanos < nanos) Long.MAX_VALUE else spentNanos + nanos
    measuredWork = true
  }

  /** Schedules deferred work without marking the viewport dirty. */
  fun scheduleDeferredFrame(scheduler: EditorDrawScheduler): Boolean {
    if (!hasDeferred) return false
    scheduler.requestDeferredFrame()
    hasDeferred = false
    return true
  }

  companion object {
    private const val NANOS_PER_MILLISECOND = 1_000_000L
    private fun toNanos(value: Float): Long {
      require(value.isFinite() && value >= 0f) { "Frame budget must be finite and non-negative" }
      val nanos = value.toDouble() * NANOS_PER_MILLISECOND
      return if (nanos >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else nanos.toLong()
    }
  }
}
